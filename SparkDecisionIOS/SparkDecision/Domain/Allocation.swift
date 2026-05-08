import Foundation

/// Where this payout should go. Splits a Spark payout into the buckets a serious driver actually
/// cares about so the headline number doesn't get spent as if it were profit.
struct Allocation: Equatable {
    let grossPay: Double
    let gasReserve: Double
    let carReserve: Double
    let taxReserve: Double
    let safeToSpendProfit: Double
}

/// Compute allocation directly from settings + raw reserves.
func allocationFor(
    grossPay: Double,
    gasReserve: Double,
    totalVehicleReserve: Double,
    taxReserveEnabled: Bool,
    taxReservePercent: Double
) -> Allocation {
    let car = max(totalVehicleReserve - gasReserve, 0)
    let profitAfterVehicleCost = grossPay - totalVehicleReserve
    let tax = taxReserveEnabled ? max(profitAfterVehicleCost * taxReservePercent, 0) : 0
    let safe = profitAfterVehicleCost - tax
    return Allocation(
        grossPay: grossPay,
        gasReserve: gasReserve,
        carReserve: car,
        taxReserve: tax,
        safeToSpendProfit: safe
    )
}

/// Convenience: derive allocation directly from `OfferMetrics`.
func allocationFor(metrics: OfferMetrics, settings: AppSettings) -> Allocation {
    allocationFor(
        grossPay: metrics.gasProfit + metrics.gasCost,
        gasReserve: metrics.gasCost,
        totalVehicleReserve: metrics.conservativeVehicleCost,
        taxReserveEnabled: settings.taxReserveEnabled,
        taxReservePercent: settings.taxReservePercent
    )
}
