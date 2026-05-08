package com.sparkdecision.app.service

/**
 * Process-wide breadcrumb used by the notification listener and the auto-launch logic.
 *
 *  - [markLeftSpark] — call when the user navigates away from Spark. Used to suppress
 *    auto-open-Spark for a 60-second grace period so we don't yank the user back in.
 *  - [setForegroundIsSpark] — called whenever the foreground package changes. Used by the
 *    notification listener to skip the bg-alerts nudge when Spark is *already* the foreground
 *    app — nudging in that case is just noise.
 */
object SparkPresenceTracker {

    private const val GRACE_MS = 60_000L

    @Volatile private var leftSparkAt: Long = 0L
    @Volatile private var sparkIsForeground: Boolean = false

    fun markLeftSpark() {
        leftSparkAt = System.currentTimeMillis()
        sparkIsForeground = false
    }

    fun userRecentlyLeftSpark(): Boolean =
        System.currentTimeMillis() - leftSparkAt < GRACE_MS

    fun setForegroundIsSpark(isSpark: Boolean) {
        sparkIsForeground = isSpark
    }

    fun isSparkInForeground(): Boolean = sparkIsForeground
}
