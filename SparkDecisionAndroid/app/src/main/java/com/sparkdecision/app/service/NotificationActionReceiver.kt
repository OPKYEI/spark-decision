package com.sparkdecision.app.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sparkdecision.app.data.ActiveTripStore

/**
 * Handles tappable actions on Spark Decision notifications:
 *
 *  - [ACTION_DISMISS]: "Got it" on a verdict notification — cancels it + snoozes the key.
 *  - [ACTION_TRIP_AT_STORE]: persistent trip notification "At store" button.
 *  - [ACTION_TRIP_LEFT_STORE]: persistent trip notification "Left store" button.
 *  - [ACTION_TRIP_DROP_OFF]: persistent trip notification "Drop-off" button (fires for each).
 *
 * Trip phase actions forward into [ActiveTripStore] and then kick [ActiveTripForegroundService]
 * to rebuild its persistent notification with the updated phase state.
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

            ACTION_TRIP_AT_STORE -> {
                ActiveTripStore.get(context).markArrivedAtStore()
                ActiveTripForegroundService.update(context)
            }

            ACTION_TRIP_LEFT_STORE -> {
                ActiveTripStore.get(context).markLeftStore()
                ActiveTripForegroundService.update(context)
            }

            ACTION_TRIP_DROP_OFF -> {
                ActiveTripStore.get(context).markDropOff()
                ActiveTripForegroundService.update(context)
            }
        }
    }

    companion object {
        const val ACTION_DISMISS = "com.sparkdecision.app.action.DISMISS_OFFER"
        const val ACTION_TRIP_AT_STORE = "com.sparkdecision.app.action.TRIP_AT_STORE"
        const val ACTION_TRIP_LEFT_STORE = "com.sparkdecision.app.action.TRIP_LEFT_STORE"
        const val ACTION_TRIP_DROP_OFF = "com.sparkdecision.app.action.TRIP_DROP_OFF"
        const val EXTRA_NOTIF_ID = "notifId"
        const val EXTRA_KEY = "snoozeKey"
        const val SNOOZE_MS = 5L * 60_000L
    }
}
