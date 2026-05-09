package com.sparkdecision.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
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
 * Posts the heads-up verdict notification.
 *
 * Three channels — one per decision tier — so the OS can apply distinct vibration patterns
 * per verdict. Channels are immutable post-creation, so vibration patterns can't be changed
 * by code after first run; ship the right defaults the first time.
 *
 * Auto-dismiss after [AUTO_DISMISS_MS]. A "Got it" action button cancels immediately and
 * snoozes the offer signature for 5 min.
 */
object OfferNotifier {

    // Channel IDs include _v3 so reinstalling over older builds picks up the new vibration
    // patterns (channel settings are sticky once a channel is created — the only way to
    // re-default is a fresh ID).
    const val CH_ACCEPT = "spark_verdict_accept_v3"
    const val CH_MAYBE = "spark_verdict_maybe_v3"
    const val CH_REJECT = "spark_verdict_reject_v3"

    private const val AUTO_DISMISS_MS = 90_000L

    @Volatile private var liveIds: Set<Int> = emptySet()

    fun ensureChannels(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java)

        if (mgr.getNotificationChannel(CH_ACCEPT) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CH_ACCEPT, "Verdicts: Accept", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Loud heads-up when Spark Decision recommends accepting an offer."
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 120L)
                    setShowBadge(true)
                }
            )
        }
        if (mgr.getNotificationChannel(CH_MAYBE) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CH_MAYBE, "Verdicts: Maybe", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Heads-up when an offer is borderline. Glance to decide."
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 100L, 80L, 100L)
                    setShowBadge(true)
                }
            )
        }
        if (mgr.getNotificationChannel(CH_REJECT) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CH_REJECT, "Verdicts: Reject", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Quieter notification when an offer is not worth taking."
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 320L)
                    setShowBadge(false)
                }
            )
        }
    }

    fun post(
        context: Context,
        offer: ParsedOffer,
        metrics: OfferMetrics,
        score: ScoreResult,
        snoozeKey: String,
    ) {
        ensureChannels(context)

        val pay = offer.pay ?: return
        val notifId = idFor(snoozeKey)
        val title = "Spark Decision: ${score.decision.label()} · ${Format.money(pay)}"
        val routeText = listOfNotNull(
            offer.miles?.let { "%.1f mi".format(it) },
            offer.minutes?.let { "$it min" },
            offer.stops?.let { if (it == 1) "1 stop" else "$it stops" },
            offer.orderType?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        val metricsLine = listOf(
            "${Format.money(metrics.payPerMile)}/mi",
            "${Format.money(metrics.payPerHour)}/hr",
            "Cash ${Format.money(metrics.cashAfterGas)}",
            "Profit ${Format.money(metrics.conservativeProfit)}",
        ).joinToString(" · ")
        val expanded = "$routeText\n$metricsLine\n${score.reason}"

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
            putExtra(NotificationActionReceiver.EXTRA_KEY, snoozeKey)
        }
        val dismissPi = PendingIntent.getBroadcast(
            context, notifId, dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val channelId = channelFor(score.decision)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(decisionColor(score.decision))
            .setColorized(true)
            .setContentTitle(title)
            .setContentText("$routeText · $metricsLine")
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(decisionPriority(score.decision))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(tapPi)
            .addAction(0, "Got it", dismissPi)
            .setTimeoutAfter(AUTO_DISMISS_MS)
            .setOnlyAlertOnce(true)

        // User can disable per-decision vibration via settings — overrides the channel default
        // for this single notification only.
        val settings = SettingsStore.get(context).current()
        if (!settings.vibrationCues) {
            builder.setDefaults(Notification.DEFAULT_LIGHTS)
        }

        try {
            context.getSystemService(NotificationManager::class.java).notify(notifId, builder.build())
            synchronized(this) { liveIds = liveIds + notifId }
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet. We surface the request from MainActivity.
        }
    }

    fun cancelAll(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java)
        synchronized(this) {
            for (id in liveIds) mgr.cancel(id)
            liveIds = emptySet()
        }
    }

    /**
     * Combined ranked-offer notification. Used when Spark shows ≥ 2 offers on screen at once.
     *
     * Title surfaces the BEST offer's pay + decision; body lists all offers ranked by score
     * (then $/mile as tiebreak), each with its decision pill, pay, and key metrics. Channel
     * is picked from the BEST offer's decision so a multi-offer screen with one ACCEPT among
     * two REJECTs still buzzes loudly.
     *
     * Single notification ID per multi-offer signature so re-renders dedupe naturally.
     */
    data class RankedItem(
        val offer: ParsedOffer,
        val metrics: OfferMetrics,
        val score: ScoreResult,
    )

    fun postMulti(
        context: Context,
        ranked: List<RankedItem>,  // already sorted: best first
        snoozeKey: String,
    ) {
        if (ranked.isEmpty()) return
        if (ranked.size == 1) {
            // Defensive: caller should send single-offers through post(), but if they get here
            // we can fall through to it.
            val r = ranked.single()
            post(context, r.offer, r.metrics, r.score, snoozeKey)
            return
        }
        ensureChannels(context)

        val best = ranked.first()
        val notifId = idFor(snoozeKey)
        val bestPay = best.offer.pay ?: 0.0
        val title = "Spark Decision: ${ranked.size} offers · BEST ${Format.money(bestPay)} · ${best.score.decision.label()}"

        val lines = ranked.mapIndexed { idx, r ->
            val pay = r.offer.pay?.let { Format.money(it) } ?: "--"
            val ppm = "${Format.money(r.metrics.payPerMile)}/mi"
            val pph = "${Format.money(r.metrics.payPerHour)}/hr"
            val rank = if (idx == 0) "#1 BEST" else "#${idx + 1}"
            val verdict = r.score.decision.label()
            val miles = r.offer.miles?.let { "%.1f mi".format(it) }.orEmpty()
            val mins = r.offer.minutes?.let { "$it min" }.orEmpty()
            val stops = r.offer.stops?.let { if (it == 1) "1 stop" else "$it stops" }.orEmpty()
            val route = listOf(miles, mins, stops).filter { it.isNotEmpty() }.joinToString(" · ")
            "$rank · $verdict · $pay · $route\n   $ppm · $pph · Profit ${Format.money(r.metrics.conservativeProfit)}"
        }.joinToString("\n\n")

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
            putExtra(NotificationActionReceiver.EXTRA_KEY, snoozeKey)
        }
        val dismissPi = PendingIntent.getBroadcast(
            context, notifId, dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, channelFor(best.score.decision))
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(decisionColor(best.score.decision))
            .setColorized(true)
            .setContentTitle(title)
            .setContentText("Tap to open · accept the BEST offer in Spark")
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(decisionPriority(best.score.decision))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(tapPi)
            .addAction(0, "Got it", dismissPi)
            .setTimeoutAfter(AUTO_DISMISS_MS)
            .setOnlyAlertOnce(true)

        val settings = SettingsStore.get(context).current()
        if (!settings.vibrationCues) {
            builder.setDefaults(Notification.DEFAULT_LIGHTS)
        }

        try {
            context.getSystemService(NotificationManager::class.java).notify(notifId, builder.build())
            synchronized(this) { liveIds = liveIds + notifId }
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet.
        }
    }

    private fun idFor(snoozeKey: String): Int = snoozeKey.hashCode() and 0x7FFFFFFF

    private fun channelFor(decision: Decision): String = when (decision) {
        Decision.ACCEPT -> CH_ACCEPT
        Decision.MAYBE -> CH_MAYBE
        Decision.REJECT -> CH_REJECT
        Decision.NEEDS_REVIEW -> CH_MAYBE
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
