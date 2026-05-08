package com.sparkdecision.app.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles the "Got it" action on a verdict notification:
 *  - Cancels the notification immediately.
 *  - Snoozes the offer's signature in [SnoozeStore] for 5 minutes so re-renders of the same
 *    Spark card don't repost it while the offer is still on screen.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DISMISS -> {
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                val key = intent.getStringExtra(EXTRA_KEY).orEmpty()
                if (notifId != -1) {
                    context.getSystemService(NotificationManager::class.java).cancel(notifId)
                }
                if (key.isNotEmpty()) {
                    SnoozeStore(context).mark(key, SNOOZE_MS)
                }
            }
        }
    }

    companion object {
        const val ACTION_DISMISS = "com.sparkdecision.app.action.DISMISS_OFFER"
        const val EXTRA_NOTIF_ID = "notifId"
        const val EXTRA_KEY = "snoozeKey"
        const val SNOOZE_MS = 5L * 60_000L
    }
}
