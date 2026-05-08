import SwiftUI

struct SettingsView: View {
    private let store = SettingsStore.shared
    private var calibStore = CalibrationStore.shared

    @State private var gas: String = ""
    @State private var mpg: String = ""
    @State private var vehicle: String = ""
    @State private var extraMin: String = ""
    @State private var taxPct: String = ""
    @State private var showRestoreConfirm = false

    var body: some View {
        Form {
            Section("Cost assumptions") {
                LabeledNumberField(label: "Gas price ($/gal)", text: $gas)
                    .onChange(of: gas) { _, new in
                        if let v = Double(new) { store.update { $0.gasPricePerGallon = v } }
                    }
                LabeledNumberField(label: "Fuel economy (mpg)", text: $mpg)
                    .onChange(of: mpg) { _, new in
                        if let v = Double(new) { store.update { $0.mpg = v } }
                    }
                LabeledNumberField(label: "Vehicle cost estimate ($/mile)", text: $vehicle)
                    .onChange(of: vehicle) { _, new in
                        if let v = Double(new) { store.update { $0.vehicleCostPerMile = v } }
                    }
                Text("Use $0.65–$0.80/mile for conservative profit. Lower values make offers " +
                     "look better than they really are. The IRS standard rate is $0.67/mile.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Text("Used to estimate profit after fuel, maintenance, tires, repairs, and depreciation.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Section("Defaults for new offers") {
                LabeledNumberField(label: "Default extra shopping minutes", text: $extraMin, decimal: false)
                    .onChange(of: extraMin) { _, new in
                        if let v = Int(new) { store.update { $0.defaultExtraShoppingMinutes = v } }
                    }
                Toggle("Round-trip miles by default (Spark × 2)",
                       isOn: Binding(
                           get: { store.settings.defaultRoundTrip },
                           set: { v in store.update { $0.defaultRoundTrip = v } }
                       ))
            }

            Section {
                Toggle("Enable tax reserve",
                       isOn: Binding(
                           get: { store.settings.taxReserveEnabled },
                           set: { v in store.update { $0.taxReserveEnabled = v } }
                       ))
                if store.settings.taxReserveEnabled {
                    LabeledNumberField(label: "Tax reserve (%)", text: $taxPct)
                        .onChange(of: taxPct) { _, new in
                            if let v = Double(new) {
                                store.update { $0.taxReservePercent = min(max(v / 100.0, 0), 0.6) }
                            }
                        }
                }
            } header: {
                Text("Tax reserve")
            } footer: {
                Text("Set aside a fraction of profit-after-vehicle-cost for self-employment + income tax. Off by default. Drivers commonly use 20–30%.")
            }

            Section {
                Toggle("Use learned calibration",
                       isOn: Binding(
                           get: { store.settings.useLearnedCalibration },
                           set: { v in store.update { $0.useLearnedCalibration = v } }
                       ))
            } header: {
                Text("Learned calibration")
            } footer: {
                let c = calibStore.calibration
                if c.hasData {
                    Text("Using ×\(String(format: "%.2f", c.milesMultiplier)) miles multiplier and +\(c.extraMinutes) min from \(c.sampleSize) of your trips. Turn this on to apply learned values instead of round-trip ×2.")
                } else {
                    Text("Not enough data yet. Need 10+ logged trips with both miles and minutes. When unlocked, replaces the round-trip ×2 multiplier and the default extra-minutes padding with values learned from your driving.")
                }
            }

            Section {
                Button("Restore defaults", role: .destructive) {
                    showRestoreConfirm = true
                }
            } footer: {
                Text("Resets to gas $4.75 / 26 mpg / $0.725 per mile.")
            }
        }
        .navigationTitle("Settings")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { seedFromStore() }
        .confirmationDialog(
            "Restore default settings?",
            isPresented: $showRestoreConfirm,
            titleVisibility: .visible
        ) {
            Button("Restore", role: .destructive) {
                store.restoreDefaults()
                seedFromStore()
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This will reset gas price, MPG, vehicle cost, default extra minutes, round-trip mode, tax reserve, and learned calibration. Your trip history is not affected.")
        }
    }

    private func seedFromStore() {
        let s = store.settings
        gas = Fmt.number(s.gasPricePerGallon, maxFractionDigits: 2)
        mpg = Fmt.number(s.mpg, maxFractionDigits: 1)
        vehicle = Fmt.number(s.vehicleCostPerMile, maxFractionDigits: 3)
        extraMin = String(s.defaultExtraShoppingMinutes)
        taxPct = Fmt.number(s.taxReservePercent * 100, maxFractionDigits: 1)
    }
}
