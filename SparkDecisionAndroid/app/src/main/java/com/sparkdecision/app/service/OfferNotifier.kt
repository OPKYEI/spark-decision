package com.sparkdecision.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.util.Log
import androidx.core.app.NotificationCompat
import com.sparkdecision.app.MainActivity
import com.sparkdecision.app.R
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.ocr.ParsedOffer
import com.sparkdecision.app.ui.Format

/**
 * Live verdict notification — the heads-up that appears while Spark is showing offers.
 *
 * Architecture (rewrite for v4.5 stability):
 *
 *  - One fixed notification id: [LIVE_VERDICT_NOTIFICATION_ID]. Single-offer or multi-offer,
 *    same slot — re-posts UPDATE the existing notification instead of stacking new ones.
 *  - One channel: [LIVE_VERDICT_CHANNEL_ID]. Channels are immutable post-creation, and we
 *    don't gain anything from per-decision channels here that custom vibration via
 *    NotificationCompat couldn't do.
 *  - setAutoCancel(false): tapping the notification does NOT dismiss it. Only explicit
 *    cancellation (from accept/reject click in Spark, or stale-offers grace expiring, or
 *    user tapping the Got it action) clears it.
 *  - No setTimeoutAfter: the AccessibilityService is the source of truth for "is this still
 *    a live offer". Time-based auto-dismiss caused notifications to vanish before a real
 *    Spark offer expired.
 *  - setOnlyAlertOnce(true): re-posts (e.g. updating from "Best $24" to "Best $25" because
 *    Spark added another offer card) update silently — they don't re-buzz.
 *
 * The lifecycle is fully driven by [SparkAccessibilityService]:
 *  - service detects valid offers → calls postLiveVerdict() (single or multi)
 *  - service detects no valid offers for the grace period → calls cancelLiveVerdict()
 *  - service sees ACCEPT/REJECT click in Spark → calls cancelLiveVerdict()
 */
object OfferNotifier {

    /** Single fixed id for live verdicts. Same slot whether it's 1 or N offers. */
    const val LIVE_VERDICT_NOTIFICATION_ID = 4401
    const val LIVE_VERDICT_CHANNEL_ID = "spark_live_verdict"
    private const val TAG = "OfferNotifier"

    fun ensureChannels(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(LIVE_VERDICT_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            LIVE_VERDICT_CHANNEL_ID,
            "Live verdicts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "The verdict for the offer Spark is currently showing you."
            enableVibration(true)
            // Single short pulse — distinct from system defaults so the driver recognizes it.
            vibrationPattern = longArrayOf(0L, 120L, 60L, 100L)
            setShowBadge(true)
        }
        mgr.createNotificationChannel(channel)
    }

    /**
     * One ranked item — same shape regardless of single or multi.
     */
    data class RankedItem(
        val offer: ParsedOffer,
        val metrics: OfferMetrics,
        val score: ScoreResult,
    )

    /**
     * Post (or update in place) the live verdict notification.
     *
     * @param ranked       Ranked offers, best first. Size 1 (single offer) or N (multi-offer).
     *                     Both go to the same notification slot.
     * @param shouldAlert  true = a fresh offer screen just appeared, buzz the user.
     *                     false = this is an update to an existing visible notification
     *                     (e.g. Spark added a card to the same multi-offer screen) — don't
     *                     re-buzz; just refresh the content.
     */
    fun postLiveVerdict(
        context: Context,
        ranked: List<RankedItem>,
        shouldAlert: Boolean,
    ) {
        if (ranked.isEmpty()) {
            cancelLiveVerdict(context)
            return
        }
        ensureChannels(context)

        val best = ranked.first()
        val isMulti = ranked.size > 1
        val allReject = ranked.all { it.score.decision == Decision.REJECT }

        val title = buildTitle(ranked, isMulti, allReject)
        val short = buildShortLine(best)
        val expanded = buildExpanded(ranked)

        // Tap → open the app, but DON'T dismiss the live notification (setAutoCancel false).
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val tapPi = PendingIntent.getActivity(
            context, LIVE_VERDICT_NOTIFICATION_ID, tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // "Got it" → user-initiated dismissal of the live notification only.
        val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_DISMISS
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, LIVE_VERDICT_NOTIFICATION_ID)
            // Empty key — the snooze/state is owned by the service now.
            putExtra(NotificationActionReceiver.EXTRA_KEY, "")
        }
        val dismissPi = PendingIntent.getBroadcast(
            context, LIVE_VERDICT_NOTIFICATION_ID, dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, LIVE_VERDICT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(decisionColor(best.score.decision))
            .setColorized(true)
            .setContentTitle(title)
            .setContentText(short)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(decisionPriority(best.score.decision))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Critical for stability: tap does NOT dismiss; system UI / shade pulldown does
            // NOT dismiss; only explicit cancellation paths do.
            .setAutoCancel(false)
            // Don't mark as ongoing — that prevents the user swiping it away if they want to.
            .setOngoing(false)
            // No setTimeoutAfter — the service decides when this notification's life ends.
            .setOnlyAlertOnce(true)
            .setContentIntent(tapPi)
            .addAction(0, "Got it", dismissPi)

        if (!shouldAlert) {
            // Update to an already-visible notification. Don't re-buzz.
            builder.setDefaults(0)
        } else {
            val settings = SettingsStore.get(context).current()
            if (!settings.vibrationCues) {
                builder.setDefaults(Notification.DEFAULT_LIGHTS)
            }
        }

        try {
            context.getSystemService(NotificationManager::class.java)
                .notify(LIVE_VERDICT_NOTIFICATION_ID, builder.build())
            Log.d(TAG, "posted live verdict: alert=$shouldAlert title='$title'")
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet — surfaced from MainActivity at first launch.
        }
    }

    fun cancelLiveVerdict(context: Context) {
        try {
            context.getSystemService(NotificationManager::class.java)
                .cancel(LIVE_VERDICT_NOTIFICATION_ID)
            Log.d(TAG, "cancelled live verdict")
        } catch (_: SecurityException) {
            // shrug
        }
    }

    /** Backwards-compatible alias used by older callers; cancels the live verdict slot. */
    fun cancelAll(context: Context) {
        cancelLiveVerdict(context)
    }

    // ---------- Title + body builders -----------------------------------------------------

    private fun buildTitle(ranked: List<RankedItem>, isMulti: Boolean, allReject: Boolean): String {
        val best = ranked.first()
        val bestPay = best.offer.pay?.let { Format.money(it) } ?: "--"
        return when {
            !isMulti -> "${best.score.decision.label()} · $bestPay"
            allReject -> "All ${ranked.size} offers REJECT · best $bestPay"
            else -> "Best of ${ranked.size}: ${best.score.decision.label()} $bestPay"
        }
    }

    private fun buildShortLine(best: RankedItem): String {
        val parts = mutableListOf<String>()
        best.offer.miles?.let { parts += "%.1f mi".format(it) }
        best.offer.minutes?.let { parts += "$it min" }
        best.offer.stops?.let { parts += if (it == 1) "1 stop" else "$it stops" }
        best.offer.orderType?.takeIf { it.isNotBlank() }?.let { parts += it }
        parts += "${Format.money(best.metrics.payPerMile)}/mi"
        parts += "${Format.money(best.metrics.payPerHour)}/hr"
        return parts.joinToString(" · ")
    }

    private fun buildExpanded(ranked: List<RankedItem>): String {
        if (ranked.size == 1) {
            val r = ranked.single()
            val routeText = listOfNotNull(
                r.offer.miles?.let { "%.1f mi".format(it) },
                r.offer.minutes?.let { "$it min" },
                r.offer.stops?.let { if (it == 1) "1 stop" else "$it stops" },
                r.offer.orderType?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            val metricsLine = listOf(
                "${Format.money(r.metrics.payPerMile)}/mi",
                "${Format.money(r.metrics.payPerHour)}/hr",
                "Cash ${Format.money(r.metrics.cashAfterGas)}",
                "Profit ${Format.money(r.metrics.conservativeProfit)}",
            ).joinToString(" · ")
            return "$routeText\n$metricsLine\n${r.score.reason}"
        }

        // Multi-offer: list each offer ranked, BEST first.
        return ranked.mapIndexed { idx, r ->
            val pay = r.offer.pay?.let { Format.money(it) } ?: "--"
            val rank = if (idx == 0) "#1 BEST" else "#${idx + 1}"
            val verdict = r.score.decision.label()
            val miles = r.offer.miles?.let { "%.1f mi".format(it) }.orEmpty()
            val mins = r.offer.minutes?.let { "$it min" }.orEmpty()
            val stops = r.offer.stops?.let { if (it == 1) "1 stop" else "$it stops" }.orEmpty()
            val route = listOf(miles, mins, stops).filter { it.isNotEmpty() }.joinToString(" · ")
            val ppm = "${Format.money(r.metrics.payPerMile)}/mi"
            val pph = "${Format.money(r.metrics.payPerHour)}/hr"
            val profit = "Profit ${Format.money(r.metrics.conservativeProfit)}"
            "$rank · $verdict · $pay · $route\n   $ppm · $pph · $profit"
        }.joinToString("\n\n")
    }

    private fun decisionPriority(decision: Decision): Int = when (decision) {
        Decision.ACCEPT, Decision.MAYBE -> NotificationCompat.PRIORITY_HIGH
        Decision.REJECT -> NotificationCompat.PRIORITY_DEFAULT
        Decision.NEEDS_REVIEW -> NotificationCompat.PRIORITY_HIGH
    }

    private fun Decision.label(): String = when (this) {
        Decision.ACCEPT -> "ACCEPT"
        Decision.MAYBE -> "MAYBE"
        Decision.REJECT -> "REJECT"
        Decision.NEEDS_REVIEW -> "REVIEW"
    }

    private fun decisionColor(decision: Decision): Int = when (decision) {
        Decision.ACCEPT -> Color.parseColor("#0B6A3A")
        Decision.MAYBE -> Color.parseColor("#B45309")
        Decision.REJECT -> Color.parseColor("#B42318")
        Decision.NEEDS_REVIEW -> Color.parseColor("#374151")
    }
}
