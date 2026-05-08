package com.sparkdecision.app.domain

/**
 * User-tunable assumptions. These get wired into [OfferInput.metrics] so the user can keep prices
 * up-to-date without us hard-coding them.
 */
data class Settings(
    val gasPricePerGallon: Double = 4.75,
    val mpg: Double = 26.0,
    val vehicleCostPerMile: Double = 0.725,
    val defaultExtraShoppingMinutes: Int = 15,
    val defaultRoundTrip: Boolean = true,
    /** When on, every payout's profit also accrues a tax reserve at [taxReservePercent]. */
    val taxReserveEnabled: Boolean = false,
    /** Fraction of profit-after-vehicle-cost to set aside for taxes (e.g. 0.20 = 20%). */
    val taxReservePercent: Double = 0.20,
    /**
     * When on, swap the hard-coded round-trip multiplier (×2) and default extra-minutes for
     * values learned from the trip history. Requires ≥ 10 logged trips with miles + minutes
     * data; the calibration silently falls back to defaults below that threshold.
     */
    val useLearnedCalibration: Boolean = false,
    /** Master switch for the accessibility-driven offer scraper. Off until the user opts in. */
    val autoCaptureEnabled: Boolean = false,

    /**
     * When Spark is in the background and an offer arrives, post our own loud notification
     * so the user knows to come back to Spark. Requires Notification access permission.
     */
    val backgroundAlertsEnabled: Boolean = false,
    /**
     * If [backgroundAlertsEnabled] is also on, *additionally* auto-bring Spark to the
     * foreground when its offer notification fires. More aggressive — should be opt-in.
     */
    val autoOpenSpark: Boolean = false,

    /**
     * Auto-tap Spark's ACCEPT button for ACCEPT-rated offers. Only fires on single-offer
     * screens (multi-offer screens always require human selection).
     */
    val autoAcceptEnabled: Boolean = false,
    /** Disarm auto-accept after one acceptance — defends against runaway accepts. */
    val autoAcceptOneShot: Boolean = true,

    /** Distinct vibration patterns per verdict so the driver can decide without looking. */
    val vibrationCues: Boolean = true,

    /** When user (or auto-accept) taps Spark's ACCEPT, start a Trip in our app automatically. */
    val autoStartTripOnAccept: Boolean = false,

    /** Persistent low-priority "Spark Decision is watching" pip — keeps the service warm. */
    val watchingPip: Boolean = true,
) {
    companion object {
        val DEFAULT = Settings()
    }
}
