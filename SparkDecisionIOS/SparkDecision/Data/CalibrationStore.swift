import Foundation
import Observation

/// Singleton wrapper around the latest `Calibration`. Updated whenever the trip list changes
/// so any screen can read it without owning DAO/SwiftData state.
@Observable
final class CalibrationStore {
    static let shared = CalibrationStore()

    private(set) var calibration: Calibration = .none

    private init() {}

    func update(trips: [Trip]) {
        calibration = CalibrationCalculator.from(trips: trips)
    }
}
