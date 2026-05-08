import Foundation
import Observation

/// In-flight trip — at most one. Persisted to UserDefaults so it survives the app being killed
/// while the user is on a delivery.
struct ActiveTrip: Codable, Equatable {
    var pay: Double
    var shownMiles: Double
    var shownMinutes: Int
    var stops: Int
    var orderType: String
    var decisionScore: Int
    var startTimestamp: Date
    var odometerStart: Double?
}

@Observable
final class ActiveTripStore {
    static let shared = ActiveTripStore()

    private let defaults: UserDefaults
    private static let key = "spark_decision_active_trip_v1"

    private(set) var current: ActiveTrip?

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        if let data = defaults.data(forKey: Self.key),
           let decoded = try? JSONDecoder().decode(ActiveTrip.self, from: data) {
            self.current = decoded
        }
    }

    func start(_ trip: ActiveTrip) {
        current = trip
        save()
    }

    func setOdometerStart(_ value: Double?) {
        guard var t = current else { return }
        t.odometerStart = value
        current = t
        save()
    }

    func clear() {
        current = nil
        defaults.removeObject(forKey: Self.key)
    }

    private func save() {
        guard let trip = current, let data = try? JSONEncoder().encode(trip) else { return }
        defaults.set(data, forKey: Self.key)
    }
}
