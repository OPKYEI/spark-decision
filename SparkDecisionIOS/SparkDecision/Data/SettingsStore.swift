import Foundation
import Observation

/// UserDefaults-backed settings store. Singleton because settings are app-global and we want
/// SwiftUI views to observe the same instance.
@Observable
final class SettingsStore {
    static let shared = SettingsStore()

    private let defaults: UserDefaults
    private static let key = "spark_decision_settings_v1"

    private(set) var settings: AppSettings

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        if let data = defaults.data(forKey: Self.key),
           let decoded = try? JSONDecoder().decode(AppSettings.self, from: data) {
            self.settings = decoded
        } else {
            self.settings = .default
        }
    }

    func update(_ transform: (inout AppSettings) -> Void) {
        var next = settings
        transform(&next)
        settings = next
        if let data = try? JSONEncoder().encode(next) {
            defaults.set(data, forKey: Self.key)
        }
    }

    func restoreDefaults() {
        update { $0 = .default }
    }
}
