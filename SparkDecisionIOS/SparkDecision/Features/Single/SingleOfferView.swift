import SwiftUI

struct SingleOfferView: View {
    @State private var pay = "17"
    @State private var stops = "2"
    @State private var sparkMiles = "5.6"
    @State private var sparkMinutes = "16"
    @State private var extraMinutes = "15"

    @State private var roundTrip = true
    @State private var shopping = true
    @State private var apartment = false
    @State private var heavy = false
    @State private var badWeather = false

    @State private var showStartTrip = false
    private let activeStore = ActiveTripStore.shared
    private let settingsStore = SettingsStore.shared

    private var input: OfferInput {
        OfferInput(
            pay: Double(pay) ?? 0,
            stops: Int(stops) ?? 1,
            sparkMiles: Double(sparkMiles) ?? 0,
            sparkMinutes: Int(sparkMinutes) ?? 0,
            extraMinutes: Int(extraMinutes) ?? 0,
            orderType: shopping ? "Shopping" : "",
            shopping: shopping,
            heavy: heavy,
            apartment: apartment,
            badWeather: badWeather,
            roundTrip: roundTrip
        )
    }

    var body: some View {
        DecisionPaletteHost {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    let settings = settingsStore.settings
                    let calibration: Calibration = settings.useLearnedCalibration
                        ? CalibrationStore.shared.calibration
                        : .none
                    let metrics = input.metrics(settings: settings, calibration: calibration)
                    let result = scoreSingle(input, metrics)
                    let valid = input.validity().isValid
                    let allocation = allocationFor(metrics: metrics, settings: settings)

                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            DecisionPill(decision: result.decision)
                            Spacer()
                            Text("Score \(result.score)")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                        }
                        Text(valid ? Fmt.money(input.pay) : "--")
                            .font(.system(size: 40, weight: .bold))
                        if valid && input.extraMinutes > 0 {
                            Text("Includes +\(input.extraMinutes) min shopping/wait")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                        }
                        Text(result.reason)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)

                        Divider()

                        HStack(alignment: .top, spacing: 16) {
                            MetricLabelValue(label: "$ / mile", value: Fmt.moneyOrDash(metrics.payPerMile, valid: valid))
                            MetricLabelValue(label: "$ / hour", value: Fmt.rateOrDash(metrics.payPerHour, valid: valid))
                        }
                        HStack(alignment: .top, spacing: 16) {
                            MetricLabelValue(label: "Cash after gas", value: Fmt.moneyOrDash(metrics.cashAfterGas, valid: valid))
                            MetricLabelValue(label: "Profit after vehicle cost", value: Fmt.moneyOrDash(metrics.conservativeProfit, valid: valid))
                        }

                        if valid {
                            Divider()
                            AllocationBlock(allocation: allocation)
                        }

                        Button {
                            startTrip(input: input, score: result.score)
                        } label: {
                            Label(
                                buttonLabel(valid: valid, decision: result.decision),
                                systemImage: "play.fill"
                            )
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 6)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(!valid || result.decision == .reject)
                        .padding(.top, 4)
                    }
                    .padding(16)
                    .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))

                    VStack(alignment: .leading, spacing: 12) {
                        Text("Offer details").font(.headline)
                        HStack(spacing: 10) {
                            LabeledNumberField(label: "Pay ($)", text: $pay)
                            LabeledNumberField(label: "Stops", text: $stops, decimal: false)
                        }
                        HStack(spacing: 10) {
                            LabeledNumberField(label: "Spark miles", text: $sparkMiles)
                            LabeledNumberField(label: "Spark minutes", text: $sparkMinutes, decimal: false)
                        }
                        LabeledNumberField(label: "Extra pickup/shopping/wait min", text: $extraMinutes, decimal: false)
                        Text("For shopping orders, add 10–30 min — Spark's shown minutes can be optimistic.")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    .padding(16)
                    .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))

                    VStack(alignment: .leading, spacing: 8) {
                        Text("Conditions").font(.headline)
                        ToggleRow(label: "Round-trip miles (Spark × 2)", on: $roundTrip)
                        ToggleRow(label: "Shopping order", on: $shopping)
                        ToggleRow(label: "Apartment / stairs / confusing drop-off", on: $apartment)
                        ToggleRow(label: "Heavy or many items", on: $heavy)
                        ToggleRow(label: "Bad weather / night / unsafe area", on: $badWeather)
                    }
                    .padding(16)
                    .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))

                    if !result.notes.isEmpty {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Why").font(.headline)
                            ForEach(result.notes, id: \.self) { Text("• " + $0).font(.subheadline) }
                        }
                        .padding(16)
                        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 16))
                    }

                    Text("Assumptions: gas $\(Fmt.number(settings.gasPricePerGallon, maxFractionDigits: 2))/gal · "
                         + "\(Fmt.number(settings.mpg, maxFractionDigits: 1)) mpg · "
                         + "vehicle $\(Fmt.number(settings.vehicleCostPerMile, maxFractionDigits: 3))/mile. Change in Settings.")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                .padding(16)
            }
            .navigationTitle("Single Offer")
            .alert("Trip started", isPresented: $showStartTrip) {
                Button("OK", role: .cancel) {}
            } message: {
                Text("Switch to the Trips tab to manage it.")
            }
        }
    }

    private func buttonLabel(valid: Bool, decision: Decision) -> String {
        switch (valid, decision) {
        case (false, _): return "Fix missing fields"
        case (_, .reject): return "Start anyway"
        default: return "Start Trip"
        }
    }

    private func startTrip(input: OfferInput, score: Int) {
        let trip = ActiveTrip(
            pay: input.pay,
            shownMiles: input.sparkMiles,
            shownMinutes: input.sparkMinutes,
            stops: input.stops,
            orderType: input.shopping ? "Shopping" : "Delivery",
            decisionScore: score,
            startTimestamp: Date(),
            odometerStart: nil
        )
        activeStore.start(trip)
        showStartTrip = true
    }
}
