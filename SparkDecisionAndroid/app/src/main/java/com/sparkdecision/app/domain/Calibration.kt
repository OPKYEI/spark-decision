package com.sparkdecision.app.domain

/**
 * Learned correction factors — applied to OfferMetrics when [Settings.useLearnedCalibration]
 * is on and we have enough trips to trust them. Replaces the hard-coded round-trip ×2 and the
 * default extra-minute padding with values derived from the user's own driving.
 */
data class Calibration(
    val milesMultiplier: Double,
    val extraMinutes: Int,
    /** Number of trips the calibration was computed from — surfaced in UI for transparency. */
    val sampleSize: Int,
    /** Median drive back ÷ card miles on logged multi-drop trips; null until there are enough. */
    val multiReturnShare: Double? = null,
) {
    val hasData: Boolean get() = sampleSize >= MIN_TRIPS && milesMultiplier > 0

    companion object {
        const val MIN_TRIPS = 10
        const val MIN_MULTI_TRIPS = 5

        /** Sentinel meaning "no calibration available — fall back to defaults". */
        val NONE = Calibration(milesMultiplier = 0.0, extraMinutes = 0, sampleSize = 0)
    }
}
