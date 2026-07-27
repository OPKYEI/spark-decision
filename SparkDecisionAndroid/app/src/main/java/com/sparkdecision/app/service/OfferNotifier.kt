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
import com.sparkdecision.app.data.PendingOfferStart
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.ocr.ParsedOffer
import com.sparkdecision.app.ui.Format

/**
 * v3.1 — single-channel heads-up verdict notifications.
 *
 *  - Notification id derived from the stable dedup key (pay+miles+stops+type, no minutes),
 *    so re-posts for the same offer naturally collide on the same id and update in place.
 *  - Different offers (different dedup key) get different ids and are independent.
 *  - `setTimeoutAfter(60_000L)` auto-dismisses each notification after 60 seconds — Spark
 *    offers typically expire in 30-45 seconds, so a 60s ceiling guarantees the user never
 *    sees a stale verdict for an offer they can no longer accept. Driven by the framework's
 *    alarm scheduler — no extra service required.
 *  - `setOnlyAlertOnce(false)`: every distinct dedup key gets a fresh heads-up alert. The
 *    dedup TTL upstream in SparkAccessibilityService is what prevents redundant alerts for
 *    parser drift.
 *
 * Read-only: no Action buttons, no PendingIntent that mutates Spark, no NotificationListener
 * interaction. Same posture as v3.0. Tap → opens our app. Swipe → dismisses.
 */
object OfferNotifier {

    const val CHANNEL_ID = "spark_decision_captures"

    /** 60 seconds — slightly longer than a typical Spark offer's countdown. */
    private const val NOTIFICATION_TIMEOUT_MS = 60_000L

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_captures),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_captures_desc)
            enableVibration(true)
            setShowBadge(true)
        }
        mgr.createNotificationChannel(channel)
    }

    fun post(
        context: Context,
        offer: ParsedOffer,
        metrics: OfferMetrics,
        score: ScoreResult,
        dedupKey: String,
        captureId: Long,
        bumpChip: String? = null,
        gasOnlyMode: Boolean = false,
    ) {
        ensureChannel(context)

        // v4.1 copy standard: every dollar figure carries a label saying what it measures.
        // Title leads with profit/hr — the decision metric — so the driver can decide from
        // the heads-up alone. In gasOnlyMode, gas-only profit leads with a label.
        val pphForTitle = if (gasOnlyMode) metrics.profitPerHourGasOnly else metrics.profitPerHour
        val title = buildTitle(offer.pay, score.decision, pphForTitle, gasOnlyMode)

        // Miles line: forward + return shown separately, return labeled with its source.
        val returnLabel = if (metrics.returnSource == "default") "est." else "measured"
        val routeText = listOfNotNull(
            offer.miles?.let { "%.1f mi + ~%.0f mi back ($returnLabel)".format(it, metrics.returnMiles) },
            "~${metrics.estimatedMinutes} min real",
            // v3.19: display drop-offs, not Spark's raw "stops" count. Spark includes
            // the Walmart pickup as stop #1 so its number is one higher than the actual
            // delivery count, which confused users comparing our notification text to
            // Spark's UI.
            offer.stops?.let {
                val drops = (it - 1).coerceAtLeast(1)
                if (drops == 1) "1 drop-off" else "$drops drop-offs"
            },
            offer.orderType?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")

        val metricsLine =
            "Profit ${Format.money(metrics.conservativeProfit)} after car costs · " +
                "(${Format.money(metrics.payPerHour)}/hr gross before costs)"

        // Verdict line (score.reason) always carries: profit/hr, the word "profit", the
        // user's threshold from Settings, and the action. Title renders above bigText, so
        // the expanded view reads: verdict+pay+profit/hr, route, labeled money line, verdict.
        // The bump chip (Section E) rides on the verdict line — negotiating info at decision
        // time.
        val verdictLine = if (bumpChip != null) "${score.reason} · $bumpChip" else score.reason
        val expanded = "$routeText\n$metricsLine\n$verdictLine"

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            PendingOfferStart.writeTo(
                this,
                pay = offer.pay ?: 0.0,
                miles = offer.miles ?: 0.0,
                minutes = offer.minutes ?: 0,
                stops = offer.stops ?: 1,
                orderType = offer.orderType.orEmpty(),
                decisionScore = score.score,
                decisionLabel = score.decision.name,
                captureId = captureId,
            )
        }
        // Use the dedupKey hash as the request code so each distinct offer gets its own
        // PendingIntent payload (otherwise FLAG_UPDATE_CURRENT just rewrites a single
        // notification's extras and tapping older still-visible notifications opens the
        // newest offer's Start Trip dialog instead of the one the user tapped).
        val pi = PendingIntent.getActivity(
            context, dedupKey.hashCode() and 0x7FFFFFFF, tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notifId = notificationIdFor(dedupKey)
        val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_DISMISS
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
            putExtra(NotificationActionReceiver.EXTRA_KEY, dedupKey)
        }
        val dismissPi = PendingIntent.getBroadcast(
            context,
            ("dismiss-$dedupKey").hashCode() and 0x7FFFFFFF,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(decisionColor(score.decision))
            .setColorized(true)
            .setContentTitle(title)
            .setContentText("$routeText · $metricsLine")
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .addAction(0, "Got it", dismissPi)
            .setOnlyAlertOnce(false)
            // Safety net: auto-dismiss after 60s so the user never acts on a stale verdict.
            .setTimeoutAfter(NOTIFICATION_TIMEOUT_MS)
            .build()

        val mgr = context.getSystemService(NotificationManager::class.java)
        try {
            mgr.notify(notifId, notif)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet — silently no-op.
        }
    }

    fun cancelForKey(context: Context, dedupKey: String) {
        context.getSystemService(NotificationManager::class.java).cancel(notificationIdFor(dedupKey))
    }

    private fun notificationIdFor(dedupKey: String): Int =
        dedupKey.hashCode() and 0x7FFFFFFF

    /**
     * v3.17: trip-start reminder. Fired by the post-accept-screen auto-detector after the
     * user accepts an offer in Spark AND no active trip is running in our app. Solves the
     * "I keep forgetting to start the trip" complaint — tap → existing StartTripDialog
     * prefilled with this capture's data → Start.
     */
    fun postTripReminder(
        context: android.content.Context,
        capture: com.sparkdecision.app.data.CapturedOffer,
    ) {
        ensureChannel(context)

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            com.sparkdecision.app.data.PendingOfferStart.writeTo(
                this,
                pay = capture.pay,
                miles = capture.sparkMiles,
                minutes = capture.sparkMinutes,
                stops = capture.stops,
                orderType = capture.orderType,
                decisionScore = capture.score,
                decisionLabel = capture.decisionRaw,
                captureId = capture.id,
            )
        }
        val requestCode = ("reminder-" + capture.id).hashCode() and 0x7FFFFFFF
        val pi = PendingIntent.getActivity(
            context, requestCode, tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val drops = (capture.stops - 1).coerceAtLeast(1)
        val stopsText = if (drops == 1) "1 drop-off" else "$drops drop-offs"
        val notif: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(Color.parseColor("#0B6A3A"))
            .setColorized(true)
            .setContentTitle("Start trip tracking?")
            .setContentText(
                "You accepted ${Format.money(capture.pay)} · " +
                    "${"%.1f".format(capture.sparkMiles)} mi · $stopsText",
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setOnlyAlertOnce(false)
            // Auto-dismiss after 2 min — by then user is well into the drive and dismissal
            // declutters the shade.
            .setTimeoutAfter(2L * 60_000L)
            .build()

        val notifId = requestCode
        try {
            context.getSystemService(NotificationManager::class.java).notify(notifId, notif)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet — silently no-op.
        }
    }

    private fun buildTitle(pay: Double?, decision: Decision, profitPerHour: Double, gasOnly: Boolean = false): String {
        val payStr = pay?.let { Format.money(it) } ?: "--"
        val label = if (gasOnly) "profit (gas only)" else "profit"
        return "${decision.label()} · $payStr → \$%.0f/hr $label".format(profitPerHour)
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
