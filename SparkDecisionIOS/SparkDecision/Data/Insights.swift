import Foundation

/// Derived stats unlocked once the trip log has at least 10 entries.
struct Insights: Equatable {
    let tripCount: Int
    let averageMilesMultiplier: Double
    let averageExtraMinutes: Double
    let averageProfitAfterVehicleCost: Double
    let averageSafeToSpendPerHour: Double
    let bestOrderType: OrderTypeRanking?
    let worstOrderType: OrderTypeRanking?
}

struct OrderTypeRanking: Equatable {
    let orderType: String
    let tripCount: Int
    let avgPayPerHour: Double
    let avgSafeToSpendPerHour: Double
}

enum InsightsCalculator {
    private static let minTrips = 10
    private static let minTripsPerType = 3

    static func from(trips: [Trip], settings: AppSettings) -> Insights? {
        guard trips.count >= minTrips else { return nil }

        let milesSamples: [Double] = trips.compactMap { t in
            guard let actual = t.actualMiles, t.shownMiles > 0, actual > 0 else { return nil }
            return actual / t.shownMiles
        }
        let minutesSamples: [Double] = trips.compactMap { t in
            guard t.shownMinutes > 0 else { return nil }
            return Double(max(t.actualMinutes - t.shownMinutes, 0))
        }
        let profitSamples: [Double] = trips.compactMap { t in
            guard let actual = t.actualMiles else { return nil }
            return t.pay - actual * settings.vehicleCostPerMile
        }
        let safePerHourSamples: [Double] = trips.compactMap { t in
            guard let actual = t.actualMiles, t.actualMinutes > 0 else { return nil }
            let profit = t.pay - actual * settings.vehicleCostPerMile
            let tax = settings.taxReserveEnabled
                ? max(profit, 0) * settings.taxReservePercent
                : 0
            let safe = profit - tax
            return safe / (Double(t.actualMinutes) / 60.0)
        }

        // Per-order-type ranking — only types with ≥ 3 trips are eligible.
        let groups = Dictionary(grouping: trips) { $0.orderType.isEmpty ? "Delivery" : $0.orderType }
        let perType: [(String, Int, Double, Double)] = groups.compactMap { key, group in
            guard group.count >= minTripsPerType else { return nil }
            let pphSamples = group.filter { $0.actualMinutes > 0 }.map(\.payPerHour)
            let s2sSamples: [Double] = group.compactMap { t in
                guard let actual = t.actualMiles, t.actualMinutes > 0 else { return nil }
                let profit = t.pay - actual * settings.vehicleCostPerMile
                let tax = settings.taxReserveEnabled
                    ? max(profit, 0) * settings.taxReservePercent
                    : 0
                return (profit - tax) / (Double(t.actualMinutes) / 60.0)
            }
            return (key, group.count, pphSamples.averageOrZero, s2sSamples.averageOrZero)
        }
        let bestRaw = perType.max(by: { $0.3 < $1.3 })
        let worstRaw = perType.min(by: { $0.3 < $1.3 })
        let best = bestRaw.map { OrderTypeRanking(orderType: $0.0, tripCount: $0.1, avgPayPerHour: $0.2, avgSafeToSpendPerHour: $0.3) }
        let worst = worstRaw.map { OrderTypeRanking(orderType: $0.0, tripCount: $0.1, avgPayPerHour: $0.2, avgSafeToSpendPerHour: $0.3) }

        // Don't surface "best == worst" when only one type qualified.
        let finalBest = best
        let finalWorst: OrderTypeRanking? = (best?.orderType == worst?.orderType) ? nil : worst

        return Insights(
            tripCount: trips.count,
            averageMilesMultiplier: milesSamples.averageOrZero,
            averageExtraMinutes: minutesSamples.averageOrZero,
            averageProfitAfterVehicleCost: profitSamples.averageOrZero,
            averageSafeToSpendPerHour: safePerHourSamples.averageOrZero,
            bestOrderType: finalBest,
            worstOrderType: finalWorst
        )
    }
}

private extension Array where Element == Double {
    var averageOrZero: Double { isEmpty ? 0 : reduce(0, +) / Double(count) }
}
