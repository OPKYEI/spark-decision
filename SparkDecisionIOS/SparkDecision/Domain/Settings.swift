import Foundation

/// User-tunable assumptions. Persisted via SettingsStore (UserDefaults).
struct AppSettings: Codable, Equatable {
    var gasPricePerGallon: Double = 4.75
    var mpg: Double = 26.0
    var vehicleCostPerMile: Double = 0.725
    var defaultExtraShoppingMinutes: Int = 15
    var defaultRoundTrip: Bool = true
    /// When on, every payout's profit also accrues a tax reserve at `taxReservePercent`.
    var taxReserveEnabled: Bool = false
    /// Fraction of profit-after-vehicle-cost to set aside (0.20 = 20%).
    var taxReservePercent: Double = 0.20
    /// Swap the hard-coded round-trip ×2 and default extra-minutes for values learned from
    /// the trip history. Requires ≥10 trips with both miles + minutes; falls back silently.
    var useLearnedCalibration: Bool = false

    static let `default` = AppSettings()
}
