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
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.ocr.ParsedOffer
import com.sparkdecision.app.ui.Format

/**
 * Posts the heads-up verdict notification — v3.0 form: single channel, minute-keyed
 * notification ID, no Got it action, no auto-dismiss timeout.
 *
 * Known issue (intentionally preserved in this baseline): when the parser produces a
 * different minutes value across re-renders of the same offer, a fresh notification
 * fires because the ID changes. Later versions (v4.1+) fix this with a persistent
 * SnoozeStore that ignores minute drift.
 */
object OfferNotifier {

    const val CHANNEL_ID = "spark_decision_captures"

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
    ) {
        ensureChannel(context)

        val title = buildTitle(offer.pay, score.decision)
        val pillText = score.decision.label()
        val payText = offer.pay?.let { Format.money(it) } ?: "--"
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

        val expanded = "$pillText  ·  $payText\n$routeText\n$metricsLine\n${score.reason}"

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            context, 0, tapIntent,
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
            .setOnlyAlertOnce(false)
            .build()

        val mgr = context.getSystemService(NotificationManager::class.java)
        try {
            mgr.notify(notificationIdFor(offer), notif)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet — silently no-op.
        }
    }

    private fun notificationIdFor(offer: ParsedOffer): Int {
        val key = listOf(
            offer.pay?.let { "%.2f".format(it) }.orEmpty(),
            offer.miles?.let { "%.1f".format(it) }.orEmpty(),
            offer.minutes?.toString().orEmpty(),
            offer.stops?.toString().orEmpty(),
        ).joinToString("|")
        return key.hashCode() and 0x7FFFFFFF
    }

    private fun buildTitle(pay: Double?, decision: Decision): String {
        val payStr = pay?.let { Format.money(it) } ?: "--"
        return "Spark Decision: ${decision.label()} · $payStr"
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
