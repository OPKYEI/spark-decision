import SwiftUI
import SwiftData

struct TripsView: View {
    @Environment(\.modelContext) private var modelContext
    @Query(sort: \Trip.endTimestamp, order: .reverse) private var trips: [Trip]

    private var activeStore = ActiveTripStore.shared
    private var settingsStore = SettingsStore.shared

    @State private var showEndSheet = false
    @State private var showAddSheet = false
    @State private var odoStartText: String = ""
    @State private var csvURL: URL?
    @State private var period: StatsPeriod = .day

    var body: some View {
        DecisionPaletteHost {
            let stats = TripStats.from(trips, vehicleCostPerMile: settingsStore.settings.vehicleCostPerMile)
            let moneySplit = MoneySplitStats.from(trips, period: period, settings: settingsStore.settings)
            let insights = InsightsCalculator.from(trips: trips, settings: settingsStore.settings)

            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if let active = activeStore.current {
                        ActiveTripCard(
                            trip: active,
                            odoStartText: $odoStartText,
                            onCancel: { activeStore.clear() },
                            onEnd: { showEndSheet = true },
                            onSetOdoStart: { activeStore.setOdometerStart($0) }
                        )
                    } else {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("No active trip").font(.headline)
                            Text("Start one from a Single Offer or a Batch card.")
                                .font(.subheadline).foregroundStyle(.secondary)
                            Button {
                                showAddSheet = true
                            } label: {
                                Label("Add completed trip", systemImage: "plus")
                            }
                            .buttonStyle(.bordered)
                        }
                        .padding(16)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 16))
                    }

                    MoneySplitCard(period: $period, stats: moneySplit)
                    InsightsCard(insights: insights, tripCount: trips.count)
                    StatsCard(stats: stats)

                    if let url = csvURL {
                        ShareLink(item: url) {
                            Label("Export CSV", systemImage: "square.and.arrow.up")
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 6)
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.large)
                    } else {
                        Button {
                            buildCSV()
                        } label: {
                            Label("Export CSV", systemImage: "square.and.arrow.up")
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 6)
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.large)
                        .disabled(trips.isEmpty)
                    }

                    Text("History · \(trips.count)").font(.headline)

                    if trips.isEmpty {
                        EmptyTripsState()
                    } else {
                        ForEach(trips) { trip in
                            TripRow(trip: trip, onDelete: { delete(trip) })
                        }
                    }

                    Spacer().frame(height: 40)
                }
                .padding(16)
            }
            .navigationTitle("Trips")
            .navigationBarTitleDisplayMode(.inline)
            .sheet(isPresented: $showEndSheet) {
                if let active = activeStore.current {
                    EndTripSheet(
                        startTimestamp: active.startTimestamp,
                        odoStart: active.odometerStart,
                        initialGasPrice: settingsStore.settings.gasPricePerGallon
                    ) { odoEnd, gasPrice, worth, notes in
                        save(active: active, odoEnd: odoEnd, gasPrice: gasPrice, worthIt: worth, notes: notes)
                    }
                }
            }
            .sheet(isPresented: $showAddSheet) {
                AddCompletedTripSheet(
                    initialGasPrice: settingsStore.settings.gasPricePerGallon
                ) { pay, milesOpt, minutes, gas, orderType, worth, notes in
                    addManualTrip(pay: pay, miles: milesOpt, minutes: minutes, gas: gas, orderType: orderType, worth: worth, notes: notes)
                }
            }
            .onAppear {
                if let v = activeStore.current?.odometerStart {
                    odoStartText = String(format: "%.1f", v)
                } else {
                    odoStartText = ""
                }
                CalibrationStore.shared.update(trips: trips)
            }
            .onChange(of: trips.count) { _, _ in
                CalibrationStore.shared.update(trips: trips)
            }
        }
    }

    private func save(active: ActiveTrip, odoEnd: Double?, gasPrice: Double, worthIt: Bool, notes: String) {
        let trip = Trip(
            pay: active.pay,
            shownMiles: active.shownMiles,
            shownMinutes: active.shownMinutes,
            stops: active.stops,
            orderType: active.orderType,
            startTimestamp: active.startTimestamp,
            endTimestamp: Date(),
            odometerStart: active.odometerStart,
            odometerEnd: odoEnd,
            gasPricePerGallon: gasPrice,
            decisionScore: active.decisionScore,
            worthIt: worthIt,
            notes: notes
        )
        modelContext.insert(trip)
        try? modelContext.save()
        activeStore.clear()
    }

    /// Encode actualMiles as `odometerStart=0, odometerEnd=actualMiles` so the existing
    /// `Trip.actualMiles` getter (`odometerEnd - odometerStart`) returns the right number.
    private func addManualTrip(
        pay: Double,
        miles: Double?,
        minutes: Int,
        gas: Double,
        orderType: String,
        worth: Bool,
        notes: String
    ) {
        let end = Date()
        let start = end.addingTimeInterval(TimeInterval(-max(minutes, 0) * 60))
        let useMiles = miles != nil && miles! >= 0
        let trip = Trip(
            pay: pay,
            shownMiles: 0,
            shownMinutes: 0,
            stops: 1,
            orderType: orderType,
            startTimestamp: start,
            endTimestamp: end,
            odometerStart: useMiles ? 0 : nil,
            odometerEnd: useMiles ? miles : nil,
            gasPricePerGallon: gas,
            decisionScore: 0,
            worthIt: worth,
            notes: notes
        )
        modelContext.insert(trip)
        try? modelContext.save()
    }

    private func delete(_ trip: Trip) {
        modelContext.delete(trip)
        try? modelContext.save()
    }

    private func buildCSV() {
        do {
            let s = settingsStore.settings
            let url = try CSVExporter.writeCSV(
                trips: trips,
                gasPricePerGallon: s.gasPricePerGallon,
                mpg: s.mpg,
                vehicleCostPerMile: s.vehicleCostPerMile
            )
            csvURL = url
        } catch {
            csvURL = nil
        }
    }
}

private struct MoneySplitCard: View {
    @Binding var period: StatsPeriod
    let stats: MoneySplitStats

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Money split").font(.headline)
                Spacer()
                Text("\(stats.completedTrips) \(stats.completedTrips == 1 ? "trip" : "trips")")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            Picker("Period", selection: $period) {
                ForEach(StatsPeriod.allCases) { p in
                    Text(p.label).tag(p)
                }
            }
            .pickerStyle(.segmented)

            Divider()
            HStack(alignment: .top, spacing: 16) {
                MetricLabelValue(label: "Gross pay", value: Fmt.money(stats.grossPay))
                MetricLabelValue(label: "Actual miles", value: String(format: "%.1f mi", stats.actualMiles))
            }
            HStack(alignment: .top, spacing: 16) {
                MetricLabelValue(label: "Active time", value: formatActive(stats.activeMinutes))
                MetricLabelValue(label: "Trips", value: "\(stats.completedTrips)")
            }

            Divider()
            AllocationBlock(
                allocation: Allocation(
                    grossPay: stats.grossPay,
                    gasReserve: stats.gasReserve,
                    carReserve: stats.carReserve,
                    taxReserve: stats.taxReserve,
                    safeToSpendProfit: stats.safeToSpend
                )
            )
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))
    }

    private func formatActive(_ min: Int) -> String {
        if min < 60 { return "\(min) min" }
        let h = min / 60
        let m = min % 60
        return m == 0 ? "\(h) hr" : "\(h)h \(m)m"
    }
}

private struct InsightsCard: View {
    let insights: Insights?
    let tripCount: Int

    @Environment(\.decisionPalette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Insights").font(.headline)
            if let insights = insights {
                Divider()
                HStack(alignment: .top, spacing: 16) {
                    MetricLabelValue(
                        label: "Avg miles multiplier",
                        value: String(format: "×%.2f", insights.averageMilesMultiplier)
                    )
                    MetricLabelValue(
                        label: "Avg extra minutes",
                        value: String(format: "%.0f min", insights.averageExtraMinutes)
                    )
                }
                HStack(alignment: .top, spacing: 16) {
                    MetricLabelValue(
                        label: "Avg profit after vehicle cost",
                        value: Fmt.money(insights.averageProfitAfterVehicleCost)
                    )
                    MetricLabelValue(
                        label: "Avg safe-to-spend / hour",
                        value: Fmt.rate(insights.averageSafeToSpendPerHour)
                    )
                }
                if let best = insights.bestOrderType {
                    Text("Best order type: \(best.orderType) · \(Fmt.rate(best.avgSafeToSpendPerHour)) safe/hr · \(best.tripCount) trips")
                        .font(.subheadline)
                        .foregroundStyle(palette.onAccept)
                }
                if let worst = insights.worstOrderType {
                    Text("Worst order type: \(worst.orderType) · \(Fmt.rate(worst.avgSafeToSpendPerHour)) safe/hr · \(worst.tripCount) trips")
                        .font(.subheadline)
                        .foregroundStyle(palette.onReject)
                }
            } else {
                let remaining = max(10 - tripCount, 0)
                Text(remaining > 0
                     ? "Log \(remaining) more \(remaining == 1 ? "trip" : "trips") to unlock insights."
                     : "Log 10 trips to unlock insights.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))
    }
}

private struct StatsCard: View {
    let stats: TripStats

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Averages · \(stats.count) trips").font(.headline)
            Divider()
            HStack(alignment: .top, spacing: 16) {
                MetricLabelValue(label: "Avg pay/hour", value: Fmt.rate(stats.avgPayPerHour))
                MetricLabelValue(label: "Avg pay/mile", value: Fmt.money(stats.avgPayPerMile))
            }
            HStack(alignment: .top, spacing: 16) {
                MetricLabelValue(label: "Avg actual miles", value: String(format: "%.1f mi", stats.avgActualMiles))
                MetricLabelValue(label: "Avg actual minutes", value: String(format: "%.0f min", stats.avgActualMinutes))
            }
            MetricLabelValue(label: "Avg profit after vehicle cost", value: Fmt.money(stats.avgConservativeProfit))
        }
        .padding(16)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))
    }
}

private struct TripRow: View {
    let trip: Trip
    let onDelete: () -> Void
    @Environment(\.decisionPalette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(trip.startTimestamp.formatted(date: .abbreviated, time: .shortened))
                    .font(.caption.weight(.semibold))
                Spacer()
                Text(trip.worthIt ? "Worth it" : "Not worth it")
                    .font(.caption.weight(.semibold))
                    .padding(.horizontal, 10).padding(.vertical, 3)
                    .background(trip.worthIt ? palette.acceptBg : palette.rejectBg, in: Capsule())
                    .foregroundStyle(trip.worthIt ? palette.onAccept : palette.onReject)
                Button(role: .destructive) { onDelete() } label: {
                    Image(systemName: "trash")
                }
                .buttonStyle(.borderless)
            }
            Text("\(trip.orderType.isEmpty ? "Delivery" : trip.orderType) · \(Fmt.money(trip.pay))")
                .font(.headline)
            let miles = trip.actualMiles.map { String(format: "%.1f mi", $0) } ?? "— mi"
            Text("\(trip.actualMinutes) min · \(miles) · \(Fmt.rate(trip.payPerHour))")
                .font(.subheadline)
                .foregroundStyle(.secondary)
            if trip.shownMiles > 0 || trip.shownMinutes > 0 {
                Text("Spark showed: \(String(format: "%.1f", trip.shownMiles)) mi / \(trip.shownMinutes) min · \(trip.stops) stops")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            if !trip.notes.isEmpty {
                Text("\"\(trip.notes)\"").font(.subheadline)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 16))
    }
}

private struct EmptyTripsState: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Image(systemName: "clock.arrow.circlepath")
                .font(.system(size: 36))
                .foregroundStyle(.secondary)
            Text("No trips logged yet").font(.title3.weight(.semibold))
            Text("Start a trip from an accepted offer, or tap Add completed trip above to back-fill one.")
                .foregroundStyle(.secondary)
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))
    }
}
