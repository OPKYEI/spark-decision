package com.sparkdecision.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.sparkdecision.app.MainActivity
import com.sparkdecision.app.R
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.ActiveTripStore
import com.sparkdecision.app.ui.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import java.util.concurrent.TimeUnit

/**
 * Persistent foreground service for the active trip.
 *
 * Lifecycle:
 *  - Started (startForegroundService) when the user begins a trip in our app.
 *  - Posts a persistent non-dismissable notification with phase-aware action buttons.
 *  - Stops itself when [ActiveTripStore] emits null (trip ended or app cleared).
 *
 * Phase states and notification content:
 *  - No store arrival yet → "Heading to store" + [At store] button.
 *  - At store, not left → "At store – shopping/picking up" + [Left store] button.
 *  - Left store, drops not done → "Delivering – drop-off N of M" + [Drop-off] button.
 *  - All drops done → "All drop-offs done – heading back" (no action button).
 *
 * Action buttons (At store / Left store / Drop-off) route through [NotificationActionReceiver]
 * so they work even when our app is not in the foreground.
 *
 * The companion [update] method is called from [NotificationActionReceiver] to re-render the
 * notification immediately after a phase-change action is received, without restarting the
 * service.
 */
class ActiveTripForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        // Post a minimal placeholder while we wait for the first store emission.
        startForeground(NOTIF_ID, buildNotification(this, null))
        ActiveTripStore.get(this).state
            .onEach { trip ->
                if (trip == null) {
                    stopSelf()
                } else {
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIF_ID, buildNotification(this, trip))
                }
            }
            .launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Idempotent: if already running, rebuild the notification to reflect latest state.
        val trip = ActiveTripStore.get(this).state.value
        if (trip == null) {
            stopSelf()
        } else {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildNotification(this, trip))
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * v4.1: FGS type is shortService (Android 14+ enforces type-appropriate use; this is a
     * trip tracker, not a dataSync). shortService is time-boxed (~3 min), so when the system
     * calls onTimeout we detach the notification instead of removing it — the trip UI stays
     * in the shade and keeps updating via [update]'s plain notify() calls, which don't need
     * the service to be alive.
     */
    override fun onTimeout(startId: Int) {
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "spark_active_trip"
        const val NOTIF_ID = 9_001

        /** Start the service when a trip begins. */
        fun start(context: Context) {
            val intent = Intent(context, ActiveTripForegroundService::class.java)
            context.startForegroundService(intent)
        }

        /**
         * Rebuild and re-post the notification from outside the service lifecycle —
         * called by [NotificationActionReceiver] after every phase action.
         */
        fun update(context: Context) {
            val trip = ActiveTripStore.get(context).state.value ?: return
            ensureChannel(context)
            context.getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildNotification(context, trip))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ActiveTripForegroundService::class.java))
        }

        fun ensureChannel(context: Context) {
            val mgr = context.getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Active trip",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Persistent notification while a Spark trip is in progress"
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }

        private fun buildNotification(context: Context, trip: ActiveTrip?): Notification {
            val tapIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val tapPi = PendingIntent.getActivity(
                context, 0, tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_notify)
                .setColor(Color.parseColor("#0B6A3A"))
                .setColorized(true)
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(tapPi)
                .setShowWhen(false)

            if (trip == null) {
                return builder
                    .setContentTitle("Trip in progress")
                    .setContentText("Tap to open Spark Decision")
                    .build()
            }

            val elapsed = elapsedLabel(trip.startTimestamp)
            val pay = Format.money(trip.pay)
            val drops = trip.totalDropOffs

            return when {
                trip.arrivedAtStoreAt == null -> {
                    // Phase 1: heading to store
                    builder
                        .setContentTitle("$pay · heading to store ($elapsed)")
                        .setContentText("${trip.shownMiles} mi · $drops drop-off${if (drops != 1) "s" else ""}")
                        .addAction(actionIntent(context, NotificationActionReceiver.ACTION_TRIP_AT_STORE, "At store"))
                        .build()
                }

                trip.leftStoreAt == null -> {
                    // Phase 2: at store
                    val storeLabel = if (trip.orderType.contains("shop", ignoreCase = true))
                        "shopping" else "picking up"
                    builder
                        .setContentTitle("$pay · at store – $storeLabel")
                        .setContentText("${durationLabel(trip.arrivedAtStoreAt)} at store · $elapsed total")
                        .addAction(actionIntent(context, NotificationActionReceiver.ACTION_TRIP_LEFT_STORE, "Left store"))
                        .build()
                }

                !trip.allDropOffsDone -> {
                    // Phase 3: delivering
                    val done = trip.dropOffMillis.size
                    builder
                        .setContentTitle("$pay · delivering – drop-off ${done + 1} of $drops")
                        .setContentText("${durationLabel(trip.leftStoreAt)} since store · $elapsed total")
                        .addAction(actionIntent(context, NotificationActionReceiver.ACTION_TRIP_DROP_OFF, "Drop-off ✓"))
                        .build()
                }

                else -> {
                    // Phase 4: all drops done, return leg
                    builder
                        .setContentTitle("$pay · all drop-offs done")
                        .setContentText("Heading back · $elapsed total · tap to end trip")
                        .build()
                }
            }
        }

        private fun actionIntent(context: Context, action: String, label: String): NotificationCompat.Action {
            val intent = Intent(context, NotificationActionReceiver::class.java).apply {
                this.action = action
            }
            val pi = PendingIntent.getBroadcast(
                context,
                action.hashCode() and 0x7FFFFFFF,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Action.Builder(0, label, pi).build()
        }

        private fun elapsedLabel(startMs: Long): String {
            val elapsedMin = TimeUnit.MILLISECONDS.toMinutes(System.currentTimeMillis() - startMs)
            return if (elapsedMin < 60) "${elapsedMin}m" else "${elapsedMin / 60}h ${elapsedMin % 60}m"
        }

        private fun durationLabel(sinceMs: Long): String {
            val mins = TimeUnit.MILLISECONDS.toMinutes(System.currentTimeMillis() - sinceMs)
            return if (mins < 60) "${mins}m" else "${mins / 60}h ${mins % 60}m"
        }
    }
}
