package com.sparkdecision.app.service

import android.content.Context
import androidx.core.content.edit

/**
 * Persistent dedupe / snooze store for offer notifications.
 *
 * - `seen(key, ttlMs)` — true if we've recently fired a notification for this offer signature.
 *   Used to debounce Spark's chatty content-changed events that re-render the same card 5+ times
 *   per second while a countdown ticks.
 * - `snooze(key, ttlMs)` — explicit user dismiss ("Got it"). Suppresses re-fires for the TTL
 *   regardless of how many times Spark re-emits the offer.
 *
 * Lives in SharedPreferences so it survives accessibility-service restarts. Auto-prunes entries
 * older than 30 minutes on every read so the store never grows unbounded.
 */
class SnoozeStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("offer_snooze", Context.MODE_PRIVATE)

    fun isActive(key: String): Boolean {
        prune()
        val expiresAt = prefs.getLong(key, 0L)
        return expiresAt > now()
    }

    fun mark(key: String, ttlMs: Long) {
        prefs.edit { putLong(key, now() + ttlMs) }
    }

    /** Build the dedupe key. Pay rounded to whole dollars + miles to one decimal — minute-stable. */
    fun keyFor(pay: Double, miles: Double, stops: Int, orderType: String): String {
        val payDollar = pay.toInt()
        val miles1 = (miles * 10).toInt() / 10.0
        return "$payDollar|$miles1|$stops|${orderType.lowercase()}"
    }

    private fun prune() {
        val cutoff = now() - PRUNE_AFTER_MS
        val all = prefs.all
        if (all.size < 64) return // cheap path — only prune when the store gets crowded
        prefs.edit {
            for ((k, v) in all) {
                val ts = v as? Long ?: continue
                if (ts < cutoff) remove(k)
            }
        }
    }

    private fun now(): Long = System.currentTimeMillis()

    companion object {
        private const val PRUNE_AFTER_MS = 30L * 60_000L
    }
}
