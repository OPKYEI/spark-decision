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
fun OfferInput.metrics(
    settings: Settings = Settings.DEFAULT,
    calibration: Calibration = Calibration.NONE,
): OfferMetrics {
    val hasMiles = sparkMiles > 0
    val hasMinutes = sparkMinutes > 0
    val multiplier = if (calibration.hasData) calibration.milesMultiplier else 2.0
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
