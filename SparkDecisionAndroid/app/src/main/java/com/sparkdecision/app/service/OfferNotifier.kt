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
import androidx.core.app.NotificationManagerCompat
import com.sparkdecision.app.MainActivity
import com.sparkdecision.app.R
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.ocr.ParsedOffer
import com.sparkdecision.app.ui.Format
import kotlin.math.absoluteValue

/**
 * Live verdict notification.
 *
 * **v4.7 — fix the silent-suppression bug:** the v4.5/v4.6 implementation reused a fixed
 * notification id (4401) AND set `setOnlyAlertOnce(true)`. Per Android's docs, that combo
 * means *only the first post in a session ever buzzes/heads-ups*; every subsequent distinct
 * offer silently updates the same shade entry without alerting the user. That matched the
 * "first offer comes, most after that don't" symptom exactly.
 *
 * Fix:
 *  - Drop `setOnlyAlertOnce(true)` entirely.
 *  - Rotate the notification id per offer-screen signature when [shouldAlert] is true: each
 *    new offer screen gets a fresh notification id so the system treats it as a brand-new
 *    record (sidesteps both `mRecentlyAlertedKeys` and `mAlertRateLimit`). The previous id is
 *    cancelled before the new one is posted to avoid pile-up in the shade.
 *  - When [shouldAlert] is false (a content update on the same screen), reuse the existing
 *    id with `setDefaults(0)` so the user doesn't get re-buzzed.
 *  - `setColorized(true)` removed — documented no-op on non-ongoing/non-MediaStyle.
 *
 * Also adds [logSilentFailureSurface] so we can see on logcat when notifications are being
 * suppressed by user/system settings (channel disabled, DND, importance demoted).
 */
object OfferNotifier {

    /** Base id for live verdicts — actual ids are derived per-screen for fresh alerts. */
    const val LIVE_VERDICT_NOTIFICATION_ID = 4401
    const val LIVE_VERDICT_CHANNEL_ID = "spark_live_verdict"
    private const val TAG = "OfferNotifier"

    /** ID range we'll rotate through. 256 distinct ids; statistically negligible collision. */
    private const val ID_ROTATION_RANGE = 256

    /** The id of the notification currently visible (or the fallback base id if none). */
    @Volatile private var currentNotificationId: Int = LIVE_VERDICT_NOTIFICATION_ID

    /** screenSignature of the currently-visible notification, for cheap reuse-vs-rotate decision. */
    @Volatile private var currentScreenSignature: String? = null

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
            vibrationPattern = longArrayOf(0L, 120L, 60L, 100L)
            setShowBadge(true)
        }
        mgr.createNotificationChannel(channel)
    }

    data class RankedItem(
        val offer: ParsedOffer,
        val metrics: OfferMetrics,
        val score: ScoreResult,
    )

    /**
     * Post (or update in place) the live verdict notification.
     *
     * @param ranked      Best-first ranked offers. Single or multi.
     * @param shouldAlert true = a fresh offer screen — buzz the user with a new notification id.
     *                    false = an update to the same screen — reuse the visible id silently.
     * @param screenSignature The engine's signature for this screen — used to keep the same id
     *                    on updates and rotate to a new id on a fresh screen.
     */
    fun postLiveVerdict(
        context: Context,
        ranked: List<RankedItem>,
        shouldAlert: Boolean,
        screenSignature: String,
    ) {
        if (ranked.isEmpty()) {
            cancelLiveVerdict(context)
            return
        }
        ensureChannels(context)
        logSilentFailureSurface(context)

        // ID strategy:
        //   shouldAlert=true            → rotate to a fresh id, cancel the old one. Fresh heads-up.
        //   shouldAlert=false (update)  → reuse currentNotificationId so the shade entry updates
        //                                 in place without buzzing.
        val notifId = if (shouldAlert) {
            val newId = idForScreen(screenSignature)
            val previousId = currentNotificationId
            if (previousId != newId) {
                runCatching {
                    context.getSystemService(NotificationManager::class.java).cancel(previousId)
                }
            }
            currentNotificationId = newId
            currentScreenSignature = screenSignature
            newId
        } else {
            currentNotificationId
        }

        val best = ranked.first()
        val isMulti = ranked.size > 1
        val allReject = ranked.all { it.score.decision == Decision.REJECT }

        val title = buildTitle(ranked, isMulti, allReject)
        val short = buildShortLine(best)
        val expanded = buildExpanded(ranked)

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val tapPi = PendingIntent.getActivity(
            context, notifId, tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_DISMISS
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
            putExtra(NotificationActionReceiver.EXTRA_KEY, "")
        }
        val dismissPi = PendingIntent.getBroadcast(
            context, notifId, dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, LIVE_VERDICT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(decisionColor(best.score.decision))
            .setContentTitle(title)
            .setContentText(short)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(decisionPriority(best.score.decision))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setOngoing(false)
            .setContentIntent(tapPi)
            .addAction(0, "Got it", dismissPi)

        if (!shouldAlert) {
            // Update to an already-visible notification — defaults=0 means no sound/vibrate.
            builder.setDefaults(0)
        } else {
            val settings = SettingsStore.get(context).current()
            if (!settings.vibrationCues) {
                builder.setDefaults(Notification.DEFAULT_LIGHTS)
            }
        }

        try {
            context.getSystemService(NotificationManager::class.java)
                .notify(notifId, builder.build())
            Log.d(TAG, "posted live verdict id=$notifId alert=$shouldAlert title='$title'")
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted — surfaced from MainActivity at first launch.
        }
    }

    fun cancelLiveVerdict(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java)
        try {
            // Cancel the currently-visible id, plus the base id as a safety net for any
            // stale notification posted by an older build.
            mgr.cancel(currentNotificationId)
            if (currentNotificationId != LIVE_VERDICT_NOTIFICATION_ID) {
                mgr.cancel(LIVE_VERDICT_NOTIFICATION_ID)
            }
            currentScreenSignature = null
            currentNotificationId = LIVE_VERDICT_NOTIFICATION_ID
            Log.d(TAG, "cancelled live verdict")
        } catch (_: SecurityException) {
            // shrug
        }
    }

    /** Backwards-compatible alias used by older callers; cancels the live verdict slot. */
    fun cancelAll(context: Context) {
        cancelLiveVerdict(context)
    }

    /**
     * Map a screenSignature to a stable notification id within the rotation range. Same
     * signature → same id (so back-to-back posts for the same screen don't flicker between
     * different ids); different signatures → very-likely different ids.
     */
    private fun idForScreen(screenSignature: String): Int {
        val hash = screenSignature.hashCode().absoluteValue
        return LIVE_VERDICT_NOTIFICATION_ID + (hash % ID_ROTATION_RANGE)
    }

    /**
     * Best-effort observability: log every condition that would silently suppress our
     * notification. None of these throw — they just make notify() a no-op visually.
     *
     * Not needed for correctness; kept for field debugging.
     */
    private fun logSilentFailureSurface(context: Context) {
        val ncCompat = NotificationManagerCompat.from(context)
        val appEnabled = ncCompat.areNotificationsEnabled()
        val mgr = context.getSystemService(NotificationManager::class.java)
        val channel = mgr.getNotificationChannel(LIVE_VERDICT_CHANNEL_ID)
        val channelImportance = channel?.importance ?: NotificationManager.IMPORTANCE_NONE
        val interruption = mgr.currentInterruptionFilter

        val problems = mutableListOf<String>()
        if (!appEnabled) problems += "app-notifications-disabled"
        if (channel == null) problems += "channel-missing"
        if (channelImportance < NotificationManager.IMPORTANCE_HIGH) {
            problems += "channel-importance=$channelImportance(<HIGH)"
        }
        when (interruption) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> problems += "DND=priority"
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> problems += "DND=alarms-only"
            NotificationManager.INTERRUPTION_FILTER_NONE -> problems += "DND=total-silence"
        }
        if (problems.isNotEmpty()) {
            Log.w(TAG, "notification-suppression risk: ${problems.joinToString(", ")}")
        }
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
