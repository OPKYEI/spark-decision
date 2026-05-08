import Foundation

/// Learned correction factors — applied to OfferMetrics when `AppSettings.useLearnedCalibration`
/// is on and we have enough trips to trust them.
struct Calibration: Equatable {
    let milesMultiplier: Double
    let extraMinutes: Int
    /// Sample size used; surfaced in UI for transparency.
    let sampleSize: Int

    var hasData: Bool { sampleSize >= Self.minTrips && milesMultiplier > 0 }

    static let minTrips = 10
    static let none = Calibration(milesMultiplier: 0, extraMinutes: 0, sampleSize: 0)
}
