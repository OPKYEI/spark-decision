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
 * Default return-trip distance from the last drop-off back to base (the Walmart pickup
 * area where the driver waits between offers). Used when stops >= 2; for 1-stop trips the
 * "forward = return" symmetric model still applies.
 *
 * v3.18 design (replaces v3.17's multiplier-based heuristic): for a multi-stop trip,
 * Spark's quoted miles is the full forward route store → s1 → s2 → … → sN. The return
 * from sN is bounded by how far Spark batches drop-offs (a service-area limit), NOT by
 * how many stops or how long the forward route was. A 9-stop / 45-mile run still ends
 * ~5-15 mi from the store — not 45 mi away. So a fixed-ish return models reality better
 * than any multiplier curve. 10 mi is a reasonable nationwide default; calibration will
 * eventually replace this with the user's measured value.
 */
internal const val DEFAULT_RETURN_DISTANCE_MILES = 10.0

fun OfferInput.metrics(
    settings: Settings = Settings.DEFAULT,
    calibration: Calibration = Calibration.NONE,
): OfferMetrics {
    val hasMiles = sparkMiles > 0
    val hasMinutes = sparkMinutes > 0
    // v3.18/v3.19: two-branch round-trip model. Spark counts the pickup as stop #1, so
    // raw `stops` is one MORE than the actual delivery-drop-off count. The branching
    // here uses dropOffs (= stops - 1) so a "2 stops" offer (1 drop-off) takes the
    // symmetric path and a "3+ stops" offer takes the fixed-return path.
    //
    //   1 drop-off:  forward = return = customer's distance, realMiles = 2 × forward.
    //                Calibration's multiplier overrides this once 10+ trips are logged.
    //   2+ drop-offs: realMiles = forward + DEFAULT_RETURN_DISTANCE_MILES. The forward
    //                 route grows with drop-offs (Spark covers all of them); return
    //                 stays roughly constant since it's bounded by Spark's service area.
    val miles = when {
        !roundTrip -> sparkMiles
        dropOffs <= 1 -> {
            val multiplier = if (calibration.hasData) calibration.milesMultiplier else 2.0
            sparkMiles * multiplier
        }
        else -> sparkMiles + DEFAULT_RETURN_DISTANCE_MILES
    }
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
