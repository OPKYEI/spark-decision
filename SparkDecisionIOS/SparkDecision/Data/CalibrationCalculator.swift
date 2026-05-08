import Foundation

/// Derives learned calibration values from the trip log.
enum CalibrationCalculator {

    static func from(trips: [Trip]) -> Calibration {
        let milesSamples: [Double] = trips.compactMap { t in
            guard let actual = t.actualMiles, t.shownMiles > 0, actual > 0 else { return nil }
            return actual / t.shownMiles
        }
        let minutesSamples: [Double] = trips.compactMap { t in
            guard t.shownMinutes > 0 else { return nil }
            return Double(max(t.actualMinutes - t.shownMinutes, 0))
        }

        let sample = min(milesSamples.count, minutesSamples.count)
        guard sample >= Calibration.minTrips else { return .none }

        let multiplier = max(milesSamples.average, 1.0)
        let avgExtra = Int(max(minutesSamples.average, 0))
        return Calibration(milesMultiplier: multiplier, extraMinutes: avgExtra, sampleSize: sample)
    }
}

private extension Array where Element == Double {
    var average: Double { isEmpty ? 0 : reduce(0, +) / Double(count) }
}
