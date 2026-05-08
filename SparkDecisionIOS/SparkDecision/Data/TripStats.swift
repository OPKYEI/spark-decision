import Foundation

struct TripStats: Equatable {
    let count: Int
    let avgPayPerHour: Double
    let avgPayPerMile: Double
    let avgActualMiles: Double
    let avgActualMinutes: Double
    let avgConservativeProfit: Double

    static let empty = TripStats(
        count: 0, avgPayPerHour: 0, avgPayPerMile: 0,
        avgActualMiles: 0, avgActualMinutes: 0, avgConservativeProfit: 0
    )

    /// Compute averages over the given trips. Profit uses the user's *current* vehicle-cost
    /// setting so the historical average always reflects today's assumptions.
    static func from(_ trips: [Trip], vehicleCostPerMile: Double) -> TripStats {
        guard !trips.isEmpty else { return .empty }

        let withMiles: [(Trip, Double)] = trips.compactMap { t in
            t.actualMiles.map { (t, $0) }
        }

        let avgPph = trips.map(\.payPerHour).average
        let avgPpm = withMiles.isEmpty ? 0 : withMiles.map { (t, m) in t.pay / m }.average
        let avgMi = withMiles.isEmpty ? 0 : withMiles.map { $0.1 }.average
        let avgMin = trips.map { Double($0.actualMinutes) }.average
        let avgProfit = withMiles.isEmpty ? 0 : withMiles.map { (t, m) in t.pay - m * vehicleCostPerMile }.average

        return TripStats(
            count: trips.count,
            avgPayPerHour: avgPph,
            avgPayPerMile: avgPpm,
            avgActualMiles: avgMi,
            avgActualMinutes: avgMin,
            avgConservativeProfit: avgProfit
        )
    }
}

private extension Array where Element == Double {
    var average: Double { isEmpty ? 0 : reduce(0, +) / Double(count) }
}
