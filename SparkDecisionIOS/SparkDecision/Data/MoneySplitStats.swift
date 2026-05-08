import Foundation

enum StatsPeriod: String, CaseIterable, Identifiable {
    case day, week, month
    var id: String { rawValue }
    var label: String {
        switch self {
        case .day: return "Today"
        case .week: return "This week"
        case .month: return "This month"
        }
    }
}

/// Period-bounded money split. Used by the Trips screen to flip Day / Week / Month with one
/// component. Values are computed against the user's *current* settings (not snapshot per trip).
struct MoneySplitStats: Equatable {
    let period: StatsPeriod
    let grossPay: Double
    let gasReserve: Double
    let carReserve: Double
    let taxReserve: Double
    let safeToSpend: Double
    let actualMiles: Double
    let activeMinutes: Int
    let completedTrips: Int

    static func empty(_ period: StatsPeriod) -> MoneySplitStats {
        .init(period: period, grossPay: 0, gasReserve: 0, carReserve: 0,
              taxReserve: 0, safeToSpend: 0, actualMiles: 0,
              activeMinutes: 0, completedTrips: 0)
    }

    static func from(_ trips: [Trip], period: StatsPeriod, settings: AppSettings, now: Date = Date()) -> MoneySplitStats {
        let cal = Calendar.current
        let granularity: Calendar.Component = {
            switch period {
            case .day: return .day
            case .week: return .weekOfYear
            case .month: return .month
            }
        }()
        let filtered = trips.filter { cal.isDate($0.endTimestamp, equalTo: now, toGranularity: granularity) }
        if filtered.isEmpty { return .empty(period) }

        let gross = filtered.reduce(0.0) { $0 + $1.pay }
        let miles = filtered.reduce(0.0) { $0 + ($1.actualMiles ?? 0) }
        let gas = miles * (settings.gasPricePerGallon / settings.mpg)
        let totalVehicle = miles * settings.vehicleCostPerMile
        let car = max(totalVehicle - gas, 0)
        let profit = gross - totalVehicle
        let tax = settings.taxReserveEnabled ? max(profit * settings.taxReservePercent, 0) : 0
        let safe = profit - tax
        let activeMin = filtered.reduce(0) { $0 + $1.actualMinutes }

        return MoneySplitStats(
            period: period,
            grossPay: gross,
            gasReserve: gas,
            carReserve: car,
            taxReserve: tax,
            safeToSpend: safe,
            actualMiles: miles,
            activeMinutes: activeMin,
            completedTrips: filtered.count
        )
    }
}
