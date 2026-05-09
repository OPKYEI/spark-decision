package com.sparkdecision.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.sparkdecision.app.MainActivity
import com.sparkdecision.app.R

/**
 * Persistent low-priority "Spark Decision is watching for offers" notification. Two purposes:
 *  1. Reassures the user the service is running.
 *  2. Reduces the chance Android kills the accessibility service mid-shift — having an
 *     ongoing notification anchored to the app raises its process priority.
 *
 * Toggle via [com.sparkdecision.app.domain.Settings.watchingPip].
 */
object WatchingPip {

    const val CHANNEL_ID = "spark_decision_watching"
    private const val NOTIF_ID = 0x5DF200

    fun show(context: Context) {
        ensureChannel(context)
        // SINGLE_TOP instead of CLEAR_TOP so an already-running activity gets a fresh intent
        // via onNewIntent() instead of being torn down. CLEAR_TOP can drop into weird
        // states (the existing activity gets recreated). NEW_TASK is required because we're
        // launching from a notification PendingIntent, not from another Activity context.
        val tap = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            context, 0, tap,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle("Spark Decision is watching")
            .setContentText("Auto-capture is on. Tap to open the app.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pi)
            // Explicit "Open" action button so there's an unambiguous tap target on devices
            // where tapping the body of an MIN-priority notification doesn't always fire.
            .addAction(0, "Open", pi)
            .build()

        try {
            context.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet — silently skip.
        }
    }

    fun hide(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    private fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Watching status",
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = "Persistent reminder that auto-capture is enabled."
            setShowBadge(false)
            enableVibration(false)
        }
        mgr.createNotificationChannel(channel)
    }
}
