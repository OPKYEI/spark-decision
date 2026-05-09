package com.sparkdecision.app.service

import android.content.Context
import androidx.core.content.edit
import kotlin.math.roundToInt

/**
 * Persistent dedupe / snooze store.
 *
 * The signature must be strong enough that the *same* offer with parser drift produces the
 * SAME key, but a *different* offer (different pay, miles, minutes, stops, or order type)
 * produces a DIFFERENT key. Earlier versions floored pay to whole dollars and ignored
 * minutes — both of which masked legitimate offer transitions and created duplicate-fire
 * bugs.
 *
 * Lives in SharedPreferences so it survives accessibility-service restarts. Auto-prunes
 * entries older than 30 minutes on read so the store never grows unbounded.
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

    /**
     * Strong offer signature.
     *
     *  - payCents     — round (not truncate) pay × 100, so $24.81 → 2481, distinct from $24.79.
     *  - milesTenths  — round miles × 10, so 5.6 → 56.
     *  - minutes      — as-is. We used to omit this; that hid 10 min → 18 min transitions.
     *  - stops        — as-is.
     *  - orderType    — trimmed + lowercased.
     */
    fun keyFor(pay: Double, miles: Double, minutes: Int, stops: Int, orderType: String): String {
        val payCents = (pay * 100).roundToInt()
        val milesTenths = (miles * 10).roundToInt()
        val type = orderType.trim().lowercase()
        return "$payCents|$milesTenths|$minutes|$stops|$type"
    }

    private fun prune() {
        val cutoff = now() - PRUNE_AFTER_MS
        val all = prefs.all
        if (all.size < 64) return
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
