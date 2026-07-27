package com.sparkdecision.app.domain

/**
 * User-tunable assumptions. Wired into [OfferInput.metrics] so the user can keep values
 * up-to-date without us hard-coding them. All v4 scoring thresholds are also here so the
 * driver can tune them for their market (Potsdam rural ≠ metro market).
 */
data class Settings(
    // ── Vehicle cost ──────────────────────────────────────────────────────────────────────
    val gasPricePerGallon: Double = 4.75,
    val mpg: Double = 26.0,
    val vehicleCostPerMile: Double = 0.725,

    // ── Time model ────────────────────────────────────────────────────────────────────────
    /** Extra minutes added on top of Spark's shown time for manual single-offer entry only.
     *  Auto-capture path always uses 0 — Spark's card already includes shop/load time.
     *  v4.0 intentionally changed this default 15 → 0 for that reason; the manual
     *  single-offer screen still exposes an editable "Extra pickup/shopping/wait min"
     *  field (seeded from this value) so the driver can add padding by hand. */
    val defaultExtraShoppingMinutes: Int = 0,
    val defaultRoundTrip: Boolean = true,
    /** Blended average speed for return-leg drive time estimate. Rural default 32 mph. */
    val avgSpeedMph: Double = 32.0,
    /** Minutes added per delivery drop-off (walk + scan + wait) for unknown-type plausibility floor. */
    val minPerDropOff: Double = 3.0,

    // ── Return distance ───────────────────────────────────────────────────────────────────
    /** Store location lat for offline geocode. Default: Potsdam Walmart. */
    val storeLatitude: Double = 44.6726,
    /** Store location lon for offline geocode. Default: Potsdam Walmart. */
    val storeLongitude: Double = -74.9896,
    /** Multiplier converting straight-line geocoded distance to road distance. */
    val ruralRoadFactor: Double = 1.3,
    /** Best-case return leg shown when no cached/geocoded value is available. */
    val returnMilesBest: Double = 5.0,
    /** Normal-case return leg (default fallback when no cache/geocode). */
    val returnMilesNormal: Double = 10.0,
    /** Worst-case return leg for scenario display. */
    val returnMilesWorst: Double = 15.0,

    // ── v4 Scoring thresholds (all tunable — rural Potsdam defaults) ──────────────────────
    /** Minimum profit/hour for ACCEPT. */
    val acceptProfitPerHour: Double = 18.0,
    /** Minimum profit/hour for MAYBE. */
    val maybeProfitPerHour: Double = 12.0,
    /** Minimum absolute profit after vehicle cost for ACCEPT. */
    val minAbsoluteProfitAccept: Double = 8.0,
    /** Cap on drop-off penalty points (risk only — time cost already in estimatedMinutes). */
    val maxStopPenalty: Int = 3,
    /** Personal drop-off ceiling: above this count a fatigue warning chip is shown.
     *  0 = no limit. Does NOT change the score — purely informational. */
    val maxDropOffs: Int = 12,

    // ── Tax reserve ───────────────────────────────────────────────────────────────────────
    val taxReserveEnabled: Boolean = false,
    val taxReservePercent: Double = 0.20,

    // ── Calibration ───────────────────────────────────────────────────────────────────────
    val useLearnedCalibration: Boolean = false,

    // ── Auto-capture ──────────────────────────────────────────────────────────────────────
    val autoCaptureEnabled: Boolean = false,
    val backgroundAlertsEnabled: Boolean = false,
    val autoOpenSpark: Boolean = false,

    // ── Gas-only mode ─────────────────────────────────────────────────────────────────────
    /**
     * When true, profitPerHour is computed from gas cost alone (pay − gas) / hours instead
     * of full vehicle cost. Useful for drivers whose vehicle is paid off — the IRS-rate
     * reserve overstates marginal cost on individual trips. Every label and reason string
     * says "profit (gas only)" so it's never confused with accounting profit. The full-cost
     * figure is still shown as a secondary number.
     */
    val gasOnlyMode: Boolean = false,

    // ── Vestigial (kept so SettingsStore keys don't break existing installs) ─────────────
    val autoAcceptEnabled: Boolean = false,
    val autoAcceptOneShot: Boolean = true,
    val vibrationCues: Boolean = true,
    val autoStartTripOnAccept: Boolean = false,
    val watchingPip: Boolean = true,
) {
    companion object {
        val DEFAULT = Settings()
    }
}
