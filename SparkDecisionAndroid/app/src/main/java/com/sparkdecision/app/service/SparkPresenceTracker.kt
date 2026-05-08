package com.sparkdecision.app.service

/**
 * Process-wide breadcrumb of when the user *intentionally* left Spark. Used to suppress the
 * auto-open-Spark behavior for a grace period after such an exit so we don't yank the user
 * back into Spark right after they swiped it away.
 *
 * Updated by [SparkAccessibilityService] via window-state-changed events. Read by
 * [SparkNotificationListenerService] when deciding whether to act on Spark's offer notification.
 */
object SparkPresenceTracker {

    private const val GRACE_MS = 60_000L

    @Volatile private var leftSparkAt: Long = 0L

    fun markLeftSpark() {
        leftSparkAt = System.currentTimeMillis()
    }

    fun userRecentlyLeftSpark(): Boolean =
        System.currentTimeMillis() - leftSparkAt < GRACE_MS
}
