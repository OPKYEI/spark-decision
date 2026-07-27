package com.sparkdecision.app.domain

enum class Decision { ACCEPT, MAYBE, REJECT, NEEDS_REVIEW }

data class OfferMetrics(
    // ── Miles ────────────────────────────────────────────────────────────────────────────
    val realMiles: Double,
    val returnMiles: Double,
    /** How the return leg was determined: "measured", "geocoded", or "default". */
    val returnSource: String,

    // ── Time ─────────────────────────────────────────────────────────────────────────────
    /** Card's shown minutes + extraMinutes, kept for display ("card says X min"). */
    val totalMinutes: Int,
    /** Realistic total including the return drive — used for ALL $/hr calculations. */
    val estimatedMinutes: Int,

    // ── Pay rates ────────────────────────────────────────────────────────────────────────
    val payPerMile: Double,
    /** Based on estimatedMinutes (real time including return). */
    val payPerHour: Double,

    // ── Vehicle cost ─────────────────────────────────────────────────────────────────────
    val gasCost: Double,
    val gasProfit: Double,
    val conservativeVehicleCost: Double,
    val conservativeProfit: Double,
    val cashAfterGas: Double,

    // ── v4 master metric ─────────────────────────────────────────────────────────────────
    /** (pay − vehicle cost) / (estimatedMinutes / 60). The real profit rate. */
    val profitPerHour: Double,
    /**
     * (pay − gas cost only) / (estimatedMinutes / 60). Used when [Settings.gasOnlyMode]
     * is true — for drivers whose vehicle is paid off and whose marginal cost per trip is
     * just fuel, not the full IRS-rate vehicle reserve.
     */
    val profitPerHourGasOnly: Double,

    // ── Allocation ───────────────────────────────────────────────────────────────────────
    val gasReserve: Double,
    val totalVehicleReserve: Double,
    val carReserve: Double,

    val hasFullRoute: Boolean,

    // ── 3-scenario display (shown when returnSource == "default" and no measured value) ──
    /** Profit/hour using best-case return leg. */
    val profitPerHourBest: Double,
    /** Profit/hour using worst-case return leg. */
    val profitPerHourWorst: Double,
)

// ── Constants ────────────────────────────────────────────────────────────────────────────

/** Legacy fallback — only used when neither cache nor geocode produces a value. */
internal const val DEFAULT_RETURN_DISTANCE_MILES = 10.0

/**
 * v4 time model.
 *
 * Spark's shown minutes covers the FORWARD job only:
 *   - Shopping offers:  shop time + delivery time (already included)
 *   - Curbside offers:  load time + delivery time (already included)
 * Neither type includes the return drive back to the store.
 *
 * For UNKNOWN/"-" type, the card's minutes has been observed to be implausible
 * (e.g. 56.7 mi / 21-stop shows 17 min). A plausibility floor based on real miles
 * corrects this: if sparkMinutes < drive time implied by miles, use the computed floor.
 *
 * Return leg: every offer type requires driving back to the store after the last drop-off.
 * returnMiles comes from [OfferInput.resolvedReturnMiles] if resolved, otherwise from the
 * 3-scenario chain (best / normal / worst). All $/hr figures use the NORMAL case by default.
 */
fun OfferInput.metrics(
    settings: Settings = Settings.DEFAULT,
    calibration: Calibration = Calibration.NONE,
): OfferMetrics {
    val hasMiles = sparkMiles > 0
    val hasMinutes = sparkMinutes > 0

    // ── Return leg ───────────────────────────────────────────────────────────────────────
    val returnMilesNormal: Double
    val returnSource: String
    if (resolvedReturnMiles != null) {
        returnMilesNormal = resolvedReturnMiles
        returnSource = resolvedReturnSource
    } else {
        returnMilesNormal = settings.returnMilesNormal
        returnSource = "default"
    }
    val returnMilesBest = if (resolvedReturnMiles != null) resolvedReturnMiles else settings.returnMilesBest
    val returnMilesWorst = if (resolvedReturnMiles != null) resolvedReturnMiles else settings.returnMilesWorst

    val returnMinutesNormal = (returnMilesNormal / settings.avgSpeedMph * 60).toInt()
    val returnMinutesBest = (returnMilesBest / settings.avgSpeedMph * 60).toInt()
    val returnMinutesWorst = (returnMilesWorst / settings.avgSpeedMph * 60).toInt()

    // ── Forward miles (round-trip or fixed-return) ────────────────────────────────────────
    // For 1 drop-off symmetric path: calibration multiplier. For 2+ drop-offs: forward + return.
    val forwardMiles = sparkMiles
    val realMiles: Double = when {
        !roundTrip -> sparkMiles
        dropOffs <= 1 -> {
            val multiplier = if (calibration.hasData) calibration.milesMultiplier else 2.0
            sparkMiles * multiplier
        }
        else -> sparkMiles + returnMilesNormal
    }
    val realMilesBest = if (dropOffs <= 1) realMiles else sparkMiles + returnMilesBest
    val realMilesWorst = if (dropOffs <= 1) realMiles else sparkMiles + returnMilesWorst

    // ── Estimated minutes ─────────────────────────────────────────────────────────────────
    val baseMinutes = (sparkMinutes + extraMinutes).coerceAtLeast(1)
    val estimatedMinutes: Int = when (orderTypeEnum) {
        OrderType.SHOPPING, OrderType.CURBSIDE -> {
            // Card already covers shop/load + delivery. Only add return.
            baseMinutes + returnMinutesNormal
        }
        OrderType.UNKNOWN -> {
            // lightPackages halves the per-drop time — quick handoffs don't take 3 min each.
            val minPerDrop = if (lightPackages) settings.minPerDropOff / 2 else settings.minPerDropOff
            val plausibleForward = ((forwardMiles / settings.avgSpeedMph * 60) +
                dropOffs * minPerDrop).toInt()
            maxOf(baseMinutes, plausibleForward) + returnMinutesNormal
        }
    }
    val estimatedMinutesBest = when (orderTypeEnum) {
        OrderType.SHOPPING, OrderType.CURBSIDE -> baseMinutes + returnMinutesBest
        OrderType.UNKNOWN -> {
            val minPerDrop = if (lightPackages) settings.minPerDropOff / 2 else settings.minPerDropOff
            val plausibleForward = ((forwardMiles / settings.avgSpeedMph * 60) +
                dropOffs * minPerDrop).toInt()
            maxOf(baseMinutes, plausibleForward) + returnMinutesBest
        }
    }
    val estimatedMinutesWorst = when (orderTypeEnum) {
        OrderType.SHOPPING, OrderType.CURBSIDE -> baseMinutes + returnMinutesWorst
        OrderType.UNKNOWN -> {
            val minPerDrop = if (lightPackages) settings.minPerDropOff / 2 else settings.minPerDropOff
            val plausibleForward = ((forwardMiles / settings.avgSpeedMph * 60) +
                dropOffs * minPerDrop).toInt()
            maxOf(baseMinutes, plausibleForward) + returnMinutesWorst
        }
    }

    val hours = estimatedMinutes / 60.0
    val hoursBest = estimatedMinutesBest / 60.0
    val hoursWorst = estimatedMinutesWorst / 60.0

    // ── Rates ─────────────────────────────────────────────────────────────────────────────
    val ppm = if (hasMiles && realMiles > 0) pay / realMiles else 0.0
    val pph = if (hasMinutes && hours > 0) pay / hours else 0.0
    val gasCost = if (hasMiles) realMiles * (settings.gasPricePerGallon / settings.mpg) else 0.0
    val totalVehicleReserve = if (hasMiles) realMiles * settings.vehicleCostPerMile else 0.0
    val conservativeProfit = if (hasMiles) pay - totalVehicleReserve else 0.0
    val carReserve = (totalVehicleReserve - gasCost).coerceAtLeast(0.0)

    val profitPerHour = if (hasMinutes && hours > 0) conservativeProfit / hours else 0.0
    val profitPerHourGasOnly = if (hasMinutes && hours > 0 && hasMiles) (pay - gasCost) / hours else 0.0

    // Scenario variants — only meaningful when returnSource == "default"
    val vehicleCostBest = if (hasMiles) realMilesBest * settings.vehicleCostPerMile else 0.0
    val vehicleCostWorst = if (hasMiles) realMilesWorst * settings.vehicleCostPerMile else 0.0
    val profitBest = if (hasMiles) pay - vehicleCostBest else 0.0
    val profitWorst = if (hasMiles) pay - vehicleCostWorst else 0.0
    val profitPerHourBest = if (hasMinutes && hoursBest > 0) profitBest / hoursBest else 0.0
    val profitPerHourWorst = if (hasMinutes && hoursWorst > 0) profitWorst / hoursWorst else 0.0

    return OfferMetrics(
        realMiles = if (hasMiles) realMiles else 0.0,
        returnMiles = returnMilesNormal,
        returnSource = returnSource,
        totalMinutes = if (hasMinutes) baseMinutes else 0,
        estimatedMinutes = if (hasMinutes) estimatedMinutes else 0,
        payPerMile = ppm,
        payPerHour = pph,
        gasCost = gasCost,
        gasProfit = if (hasMiles) pay - gasCost else 0.0,
        conservativeVehicleCost = totalVehicleReserve,
        conservativeProfit = conservativeProfit,
        cashAfterGas = if (hasMiles) pay - gasCost else 0.0,
        profitPerHour = profitPerHour,
        profitPerHourGasOnly = profitPerHourGasOnly,
        gasReserve = gasCost,
        totalVehicleReserve = totalVehicleReserve,
        carReserve = carReserve,
        hasFullRoute = hasMiles && hasMinutes,
        profitPerHourBest = profitPerHourBest,
        profitPerHourWorst = profitPerHourWorst,
    )
}
