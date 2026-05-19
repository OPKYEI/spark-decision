package com.sparkdecision.app.domain

enum class Decision { ACCEPT, MAYBE, REJECT, NEEDS_REVIEW }

data class OfferMetrics(
    val realMiles: Double,
    val totalMinutes: Int,
    val payPerMile: Double,
    val payPerHour: Double,
    /** Estimated fuel cost over [realMiles]. Same as [gasReserve] — kept for compatibility. */
    val gasCost: Double,
    /** Pay − fuel cost. Same as [cashAfterGas]. */
    val gasProfit: Double,
    /** [realMiles] × vehicleCostPerMile. Same as [totalVehicleReserve]. */
    val conservativeVehicleCost: Double,
    /** Pay − [conservativeVehicleCost]. "Profit after vehicle cost" in user-facing copy. */
    val conservativeProfit: Double,
    /** Immediate fuel-adjusted cash (= pay - gasCost). */
    val cashAfterGas: Double,

    // ---- Allocation fields ---------------------------------------------------
    /** Set this aside for fuel. Equal to [gasCost]. */
    val gasReserve: Double,
    /** Total per-mile vehicle cost over [realMiles]. Equal to [conservativeVehicleCost]. */
    val totalVehicleReserve: Double,
    /** Non-gas portion of the vehicle reserve — for tires, brakes, depreciation, etc. */
    val carReserve: Double,

    /** True only when both miles AND minutes were positive — gates display of $/mile/$/hour. */
    val hasFullRoute: Boolean,
)

/**
 * Compute metrics. When [calibration] has data (≥ 10 trips), its multiplier replaces the
 * hard-coded ×2 round-trip; otherwise the original 2.0 multiplier is used. The caller controls
 * whether calibration is supplied at all — the metrics function itself is settings-agnostic
 * about whether learned values are "on".
 */
/**
 * Default round-trip multiplier — used before learned calibration kicks in.
 *
 * v3.17: stops-aware. The old fixed 2.0× assumed the return drive equals the forward leg
 * — true for 1-stop offers (out and back) but wildly wrong for multi-stop runs. Spark's
 * quoted miles already cover the path through all N stops; the return is only the distance
 * from the LAST stop back to base, which doesn't grow with N. So the ratio
 * total/forward = 1 + return/forward shrinks as forward grows.
 *
 * Heuristic: assume `return ≈ forward / stops` (the last stop is roughly the "centroid" of
 * the stop distribution). Multiplier = 1 + 1/stops. Clamped to [1.2, 2.0] so the model
 * never goes below 20% extra for the drive back and never above the original 2.0×.
 *
 *   1 stop  → 2.00×   (unchanged)
 *   2 stops → 1.50×
 *   3 stops → 1.33×
 *   4 stops → 1.25×
 *   5+      → 1.20×   (floor)
 */
internal fun defaultRoundTripMultiplier(stops: Int): Double {
    val n = stops.coerceAtLeast(1)
    return (1.0 + 1.0 / n).coerceIn(1.2, 2.0)
}

fun OfferInput.metrics(
    settings: Settings = Settings.DEFAULT,
    calibration: Calibration = Calibration.NONE,
): OfferMetrics {
    val hasMiles = sparkMiles > 0
    val hasMinutes = sparkMinutes > 0
    val multiplier = if (calibration.hasData) calibration.milesMultiplier
                     else defaultRoundTripMultiplier(stops)
    val miles = if (roundTrip) sparkMiles * multiplier else sparkMiles
    val minutes = (sparkMinutes + extraMinutes).coerceAtLeast(1)
    val hours = minutes / 60.0
    val ppm = if (hasMiles && miles > 0) pay / miles else 0.0
    val pph = if (hasMinutes && hours > 0) pay / hours else 0.0
    val gasCost = if (hasMiles) miles * (settings.gasPricePerGallon / settings.mpg) else 0.0
    val totalVehicleReserve = if (hasMiles) miles * settings.vehicleCostPerMile else 0.0
    val carReserve = (totalVehicleReserve - gasCost).coerceAtLeast(0.0)

    return OfferMetrics(
        realMiles = if (hasMiles) miles else 0.0,
        totalMinutes = if (hasMinutes) minutes else 0,
        payPerMile = ppm,
        payPerHour = pph,
        gasCost = gasCost,
        gasProfit = if (hasMiles) pay - gasCost else 0.0,
        conservativeVehicleCost = totalVehicleReserve,
        conservativeProfit = if (hasMiles) pay - totalVehicleReserve else 0.0,
        cashAfterGas = if (hasMiles) pay - gasCost else 0.0,
        gasReserve = gasCost,
        totalVehicleReserve = totalVehicleReserve,
        carReserve = carReserve,
        hasFullRoute = hasMiles && hasMinutes,
    )
}
