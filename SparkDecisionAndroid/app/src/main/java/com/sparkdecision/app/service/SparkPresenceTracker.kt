package com.sparkdecision.app.service

/**
 * Process-wide breadcrumb for whether Spark is the user's active app.
 *
 * **Why this matters:** Spark fires its own offer-arrival FCM notification, which causes the
 * SystemUI notification shade to briefly become the topmost window. That fires a
 * TYPE_WINDOW_STATE_CHANGED accessibility event with `package = com.android.systemui`. If we
 * naively flipped `sparkIsForeground = false` on every non-Spark window event, the very
 * notification shade caused by Spark's own offer alert would mark Spark as backgrounded for a
 * fraction of a second — long enough for our [SparkNotificationListenerService] to see
 * `isSparkInForeground() == false` and post the "Spark has an offer — open Spark" nudge,
 * even though the user is staring at Spark.
 *
 * **The rule:** presence is updated only via these two entry points:
 *   - [markSparkForeground]: called from any Spark accessibility event (any type, not just
 *     window-state). Sets `sparkIsForeground = true` immediately.
 *   - [markLeftSpark]: called only after the leave-debounce job in
 *     [SparkAccessibilityService.handleWindowState] has confirmed (via 2+ seconds with no
 *     Spark events) that the user has actually navigated away. Flips false.
 *
 * Transient overlays — notification shade, IME, peek windows, our own POPUP_WINDOW for app
 * actions — do NOT touch presence.
 */
object SparkPresenceTracker {

    private const val GRACE_MS = 60_000L

    @Volatile private var leftSparkAt: Long = 0L
    @Volatile private var sparkIsForeground: Boolean = false

    fun markSparkForeground() {
        sparkIsForeground = true
    }

    fun markLeftSpark() {
        leftSparkAt = System.currentTimeMillis()
        sparkIsForeground = false
    }

    fun userRecentlyLeftSpark(): Boolean =
        System.currentTimeMillis() - leftSparkAt < GRACE_MS

    /** Legacy entry point used by older callers — preserved for source compatibility. */
    @Deprecated(
        "Use markSparkForeground() / markLeftSpark() — true sets foreground, false is ignored " +
            "to avoid transient overlays incorrectly clearing presence.",
        replaceWith = ReplaceWith("if (isSpark) markSparkForeground()"),
    )
    fun setForegroundIsSpark(isSpark: Boolean) {
        if (isSpark) markSparkForeground()
        // Intentionally ignore false here — only markLeftSpark may flip presence off.
    }

    fun isSparkInForeground(): Boolean = sparkIsForeground
}
