import Foundation

enum Decision: String, CaseIterable {
    case accept = "ACCEPT"
    case maybe = "MAYBE"
    case reject = "REJECT"
    case needsReview = "NEEDS REVIEW"
}

struct OfferMetrics: Equatable {
    var realMiles: Double
    var totalMinutes: Int
    var payPerMile: Double
    var payPerHour: Double
    /// Estimated fuel cost over `realMiles`. Same as `gasReserve` — kept for compatibility.
    var gasCost: Double
    /// Pay − fuel cost. Same as `cashAfterGas`.
    var gasProfit: Double
    /// `realMiles` × vehicleCostPerMile. Same as `totalVehicleReserve`.
    var conservativeVehicleCost: Double
    /// "Profit after vehicle cost" in user-facing copy.
    var conservativeProfit: Double
    /// Immediate fuel-adjusted cash (= pay - gasCost).
    var cashAfterGas: Double

    // ---- Allocation fields ---------------------------------------------------
    /// Set this aside for fuel.
    var gasReserve: Double
    /// Total per-mile vehicle cost over `realMiles`.
    var totalVehicleReserve: Double
    /// Non-gas portion — for tires, brakes, depreciation, etc.
    var carReserve: Double

    /// True only when both miles AND minutes were positive — gates per-mile/per-hour display.
    var hasFullRoute: Bool
}

extension OfferInput {
    /// Compute metrics. When `calibration` has data (≥10 trips), its multiplier replaces the
    /// hard-coded ×2 round-trip; otherwise the original 2.0 multiplier is used.
    func metrics(settings: AppSettings = .default, calibration: Calibration = .none) -> OfferMetrics {
        let hasMiles = sparkMiles > 0
        let hasMinutes = sparkMinutes > 0
        let multiplier = calibration.hasData ? calibration.milesMultiplier : 2.0
        let miles = roundTrip ? sparkMiles * multiplier : sparkMiles
        let minutes = max(sparkMinutes + extraMinutes, 1)
        let hours = Double(minutes) / 60.0
        let ppm = (hasMiles && miles > 0) ? pay / miles : 0
        let pph = (hasMinutes && hours > 0) ? pay / hours : 0
        let gasCost = hasMiles ? miles * (settings.gasPricePerGallon / settings.mpg) : 0
        let totalVehicleReserve = hasMiles ? miles * settings.vehicleCostPerMile : 0
        let carReserve = max(totalVehicleReserve - gasCost, 0)

        return OfferMetrics(
            realMiles: hasMiles ? miles : 0,
            totalMinutes: hasMinutes ? minutes : 0,
            payPerMile: ppm,
            payPerHour: pph,
            gasCost: gasCost,
            gasProfit: hasMiles ? pay - gasCost : 0,
            conservativeVehicleCost: totalVehicleReserve,
            conservativeProfit: hasMiles ? pay - totalVehicleReserve : 0,
            cashAfterGas: hasMiles ? pay - gasCost : 0,
            gasReserve: gasCost,
            totalVehicleReserve: totalVehicleReserve,
            carReserve: carReserve,
            hasFullRoute: hasMiles && hasMinutes
        )
    }
}
