package com.sparkdecision.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Color
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.sparkdecision.app.R
import com.sparkdecision.app.data.SettingsStore

/**
 * Listens for notifications from Spark Driver. When Spark posts its "you have offers to
 * preview" alert and Spark isn't currently the foreground app, we either:
 *
 *   A. post our own urgent notification ("Spark has an offer — open it"), or
 *   B. auto-launch Spark to bring the offer card to the foreground so our accessibility
 *      service can read it.
 *
 * Behavior is gated by [SettingsStore.current().backgroundAlertsEnabled] (master) and
 * [SettingsStore.current().autoOpenSpark] (B).
 *
 * Hard guard: if [SparkPresenceTracker.userRecentlyLeftSpark] is true (i.e. the user
 * intentionally backed out of Spark within the last 60 seconds), we suppress the auto-launch
 * path. The user can still be nudged via option A — but we'll never resurrect Spark right
 * after the user closed it.
 *
 * Activation: the user must grant Notification access in
 * Settings → Apps → Special access → Notification access. One-time.
 */
class SparkNotificationListenerService : NotificationListenerService() {

    @Volatile private var lastTriggerAt = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName.orEmpty()
        if (pkg == packageName) return  // ignore our own notifications

        val looksLikeSpark = pkg.contains("spark", ignoreCase = true) ||
            pkg.contains("walmart", ignoreCase = true)
        if (!looksLikeSpark) return

        // Read the notification body — Spark's offer alert text is something like
        // "You have offers to preview" / "Retrieving location to match you with nearby offers".
        // Either is good enough as a trigger; both indicate Spark wants the user's attention.
        val text = readText(sbn.notification).lowercase()
        val looksLikeOffer = "offer" in text || "preview" in text
        if (!looksLikeOffer) return

        // Debounce — Spark sometimes updates the same notification several times.
        val now = SystemClock.elapsedRealtime()
        if (now - lastTriggerAt < 5_000L) return
        lastTriggerAt = now

        val settings = SettingsStore.get(applicationContext).current()
        if (!settings.backgroundAlertsEnabled) {
            Log.d(TAG, "spark FCM seen, but backgroundAlerts disabled — no nudge")
            return
        }

        // Skip the nudge / auto-open path if Spark is already in the foreground — user is
        // staring at the offer, the accessibility service will post the verdict, and a
        // separate nudge is just noise.
        //
        // Presence tracking was made robust to transient overlays (notification shade, IME,
        // peek windows) in v4.8 — see SparkPresenceTracker docs. If isSparkInForeground()
        // returns false here, the user really has navigated away from Spark.
        if (SparkPresenceTracker.isSparkInForeground()) {
            Log.d(TAG, "spark FCM seen, but Spark IS foreground — suppressing nudge")
            return
        }

        Log.d(TAG, "spark FCM seen, Spark is background — posting nudge (autoOpen=${settings.autoOpenSpark})")
        if (settings.autoOpenSpark && !SparkPresenceTracker.userRecentlyLeftSpark()) {
            launchSpark(pkg)
        } else {
            postNudgeNotification(pkg)
        }
    }

    private fun readText(n: Notification?): String {
        if (n == null) return ""
        val extras = n.extras ?: return ""
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        return "$title $body $big $sub"
    }

    private fun launchSpark(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
        )
        runCatching { startActivity(intent) }
    }

    private fun postNudgeNotification(sparkPkg: String) {
        ensureNudgeChannel()

        val openIntent = packageManager.getLaunchIntentForPackage(sparkPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        } ?: Intent()
        val pi = PendingIntent.getActivity(
            applicationContext, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = NotificationCompat.Builder(applicationContext, NUDGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(Color.parseColor("#7CD9A1"))
            .setColorized(true)
            .setContentTitle("Spark has an offer")
            .setContentText("Tap to open Spark — verdict will appear automatically.")
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pi)
            // Cleared automatically after 60s — by then the offer is likely gone anyway.
            .setTimeoutAfter(60_000L)
            .build()

        try {
            getSystemService(NotificationManager::class.java).notify(NUDGE_NOTIF_ID, notif)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted; silently no-op.
        }
    }

    private fun ensureNudgeChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(NUDGE_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            NUDGE_CHANNEL_ID,
            "Spark offer alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Loud alerts when Spark sends an offer while in the background."
            enableVibration(true)
            setShowBadge(true)
        }
        mgr.createNotificationChannel(channel)
    }

    companion object {
        const val NUDGE_CHANNEL_ID = "spark_decision_offer_nudge"
        const val NUDGE_NOTIF_ID = 0x5DF101  // arbitrary stable id
        private const val TAG = "SparkNudgeListener"
    }
}
