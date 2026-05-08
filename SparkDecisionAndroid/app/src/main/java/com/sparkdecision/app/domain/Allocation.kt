package com.sparkdecision.app.domain

/**
 * Where this payout should go. Splits a Spark payout into the buckets a serious driver actually
 * cares about so the headline number doesn't get spent as if it were profit.
 *
 *   gross = pay
 *   gasReserve            ≈ how much fuel this trip will consume
 *   carReserve            ≈ what to set aside for tires, brakes, repairs, depreciation, etc.
 *   taxReserve (optional) ≈ self-employment + federal income taxes on the profit
 *   safeToSpend           = the rest. The number that's actually yours.
 *
 * carReserve is *strictly* the non-gas portion of the per-mile vehicle cost — gas is its own
 * line so the bar visualization renders cleanly without double-counting.
 */
data class Allocation(
    val grossPay: Double,
    val gasReserve: Double,
    val carReserve: Double,
    val taxReserve: Double,
    val safeToSpendProfit: Double,
)

fun allocationFor(
    grossPay: Double,
    gasReserve: Double,
    totalVehicleReserve: Double,
    taxReserveEnabled: Boolean,
    taxReservePercent: Double,
): Allocation {
    val car = (totalVehicleReserve - gasReserve).coerceAtLeast(0.0)
    val profitAfterVehicleCost = grossPay - totalVehicleReserve
    val tax = if (taxReserveEnabled) {
        (profitAfterVehicleCost * taxReservePercent).coerceAtLeast(0.0)
    } else 0.0
    val safe = profitAfterVehicleCost - tax
    return Allocation(
        grossPay = grossPay,
        gasReserve = gasReserve,
        carReserve = car,
        taxReserve = tax,
        safeToSpendProfit = safe,
    )
}

/** Convenience overload that pulls reserves directly off [OfferMetrics]. */
fun allocationFor(metrics: OfferMetrics, settings: Settings): Allocation =
    allocationFor(
        grossPay = metrics.gasProfit + metrics.gasCost,  // grossPay = gasProfit + gasCost
        gasReserve = metrics.gasCost,
        totalVehicleReserve = metrics.conservativeVehicleCost,
        taxReserveEnabled = settings.taxReserveEnabled,
        taxReservePercent = settings.taxReservePercent,
    )
