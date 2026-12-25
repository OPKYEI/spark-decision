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
import com.sparkdecision.app.domain.live.RankedLiveOffer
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

    private const val VERDICT_NOTIF_ID = 0x5DF300
    private const val MAX_LINES = 5

    /** One notification ranking every offer currently known, best first. */
    fun post(
        context: Context,
        ranked: List<RankedLiveOffer>,
        acceptAt: List<Double?>,
        shaky: List<Boolean>,
        dedupKey: String,
        captureId: Long,
        bumpChip: String? = null,
        gasOnlyMode: Boolean = false,
        alert: Boolean = true,
    ) {
        ensureChannel(context)
        val (offer, metrics, score) = ranked.first()
        val pph = if (gasOnlyMode) metrics.profitPerHourGasOnly else metrics.profitPerHour
        val more = if (ranked.size > 1) " (+${ranked.size - 1})" else ""
        val title = buildTitle(offer.pay, score.decision, pph, gasOnlyMode) + more

        val lines = ranked.take(MAX_LINES).mapIndexed { i, r -> line(i + 1, r, acceptAt[i], shaky[i], gasOnlyMode) }
        val returnLabel = when (metrics.returnSource) {
            "default" -> "est."
            else -> metrics.returnSource
        }
        val detail = listOfNotNull(
            "Top: ~${metrics.estimatedMinutes} min, ~%.0f mi back ($returnLabel)".format(metrics.returnMiles),
            offer.destinationArea,
            bumpChip,
        ).joinToString(" · ")
        val expanded = (lines + detail).joinToString("\n")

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

        val notifId = VERDICT_NOTIF_ID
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
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .addAction(0, "Got it", dismissPi)
            // Buzz for a new offer only, not when an existing list is re-read.
            .setOnlyAlertOnce(!alert)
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

    fun cancelVerdict(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(VERDICT_NOTIF_ID)
    }

    private fun line(rank: Int, r: RankedLiveOffer, acceptAt: Double?, shaky: Boolean, gasOnly: Boolean): String {
        val pph = if (gasOnly) r.metrics.profitPerHourGasOnly else r.metrics.profitPerHour
        val drops = r.offer.stops?.let { (it - 1).coerceAtLeast(1) }
        return listOfNotNull(
            "$rank. ${r.score.decision.label()} ${Format.money(r.offer.pay ?: 0.0)}",
            "\$%.0f/hr".format(pph),
            r.offer.miles?.let { "%.0f mi".format(it) },
            drops?.let { "$it drop${if (it == 1) "" else "s"}" },
            acceptAt?.let { "yes at ${Format.money(it)}" },
            "only if it ends close".takeIf { shaky },
        ).joinToString(" · ")
    }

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
