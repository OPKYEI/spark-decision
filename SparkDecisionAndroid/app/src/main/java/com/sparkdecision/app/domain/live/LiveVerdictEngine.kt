package com.sparkdecision.app.domain.live

/**
 * Pure state machine for the live verdict notification.
 *
 * Inputs are decisions about what's currently visible on-screen; outputs are commands the
 * Android layer must execute. No Android types here — fully unit-testable on the JVM.
 *
 * Lifecycle rules (the same rules that motivated the v4.5 rewrite, now in one place):
 *
 *   1. Same screen signature as last post → [LiveVerdictCommand.Keep]. No double-fire, no
 *      duplicate captures.
 *
 *   2. New screen signature → [LiveVerdictCommand.PostOrUpdate]. `isFreshScreen` is true only
 *      when there was no notification at all before this; subsequent updates to a visible
 *      notification (e.g. Spark added a card) should not re-buzz the user.
 *
 *   3. Empty offers within [noOfferGraceMs] of last valid sighting → [LiveVerdictCommand.Keep].
 *      One empty parse during a Spark re-render shouldn't tear the notification down.
 *
 *   4. Empty offers AFTER the grace period → [LiveVerdictCommand.Cancel].
 *
 *   5. User accept/reject in Spark → [LiveVerdictCommand.Cancel] via [onUserAcceptedOrRejected].
 *
 *   6. User truly leaves Spark → [LiveVerdictCommand.Cancel] via [onTrueLeaveSpark].
 *
 *   7. SystemUI / shade pulldown / app switcher → [LiveVerdictCommand.Keep] via
 *      [onSystemUiOrNotificationShade]. Those events should never tear the notification down.
 */
class LiveVerdictEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val noOfferGraceMs: Long = DEFAULT_NO_OFFER_GRACE_MS,
) {
    private var lastPostedScreenSignature: String? = null
    private var lastValidOffersSeenAt: Long = 0L
    private var notificationVisible: Boolean = false

    /** Set of offer signatures we've inserted captures for, with their timestamps. */
    private val captureLastInsertAt: MutableMap<String, Long> = mutableMapOf()

    fun onVisibleOffers(ranked: List<RankedLiveOffer>): LiveVerdictCommand {
        val now = clockMs()

        if (ranked.isEmpty()) {
            return if (notificationVisible &&
                lastValidOffersSeenAt > 0L &&
                now - lastValidOffersSeenAt >= noOfferGraceMs
            ) {
                clearState()
                LiveVerdictCommand.Cancel("No valid visible offers after grace")
            } else {
                LiveVerdictCommand.Keep
            }
        }

        lastValidOffersSeenAt = now

        val screenSig = RankedLiveOffer.screenSignatureOf(ranked)
        if (screenSig == lastPostedScreenSignature) {
            return LiveVerdictCommand.Keep
        }

        val isFresh = !notificationVisible
        val capture = shouldCaptureNow(screenSig, now)

        lastPostedScreenSignature = screenSig
        notificationVisible = true

        return LiveVerdictCommand.PostOrUpdate(
            ranked = ranked,
            screenSignature = screenSig,
            isFreshScreen = isFresh,
            captureThisScreen = capture,
        )
    }

    fun onUserAcceptedOrRejected(): LiveVerdictCommand.Cancel {
        clearState()
        return LiveVerdictCommand.Cancel("User accepted/rejected visible offer")
    }

    fun onTrueLeaveSpark(): LiveVerdictCommand.Cancel {
        clearState()
        return LiveVerdictCommand.Cancel("User left Spark")
    }

    fun onSystemUiOrNotificationShade(): LiveVerdictCommand = LiveVerdictCommand.Keep

    /** Suppress capture writes for the same screenSig within [CAPTURE_DEDUPE_MS]. */
    private fun shouldCaptureNow(screenSig: String, now: Long): Boolean {
        val last = captureLastInsertAt[screenSig]
        if (last != null && now - last < CAPTURE_DEDUPE_MS) return false
        captureLastInsertAt[screenSig] = now
        // Prune older entries opportunistically.
        val cutoff = now - CAPTURE_DEDUPE_MS
        captureLastInsertAt.entries.removeAll { it.value < cutoff && it.key != screenSig }
        return true
    }

    private fun clearState() {
        lastPostedScreenSignature = null
        lastValidOffersSeenAt = 0L
        notificationVisible = false
    }

    companion object {
        const val DEFAULT_NO_OFFER_GRACE_MS = 1500L
        const val CAPTURE_DEDUPE_MS = 90_000L
    }
}
