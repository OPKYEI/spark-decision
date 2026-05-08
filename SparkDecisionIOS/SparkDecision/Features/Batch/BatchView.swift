import SwiftUI
import PhotosUI
import UIKit

struct BatchView: View {
    @Bindable var model: BatchModel
    @State private var photoPicker: [PhotosPickerItem] = []
    @State private var editingEntry: OfferEntry?
    @State private var startTripAlert = false
    private let activeStore = ActiveTripStore.shared
    private let settingsStore = SettingsStore.shared

    var body: some View {
        DecisionPaletteHost {
            let settings = settingsStore.settings
            let calibration: Calibration = settings.useLearnedCalibration
                ? CalibrationStore.shared.calibration
                : .none
            let ranked = model.computeRanked(settings: settings, calibration: calibration)
            let validCount = ranked.filter { $0.validity.isValid }.count
            let needsReviewCount = ranked.count - validCount
            let best = ranked.first { $0.validity.isValid && $0.rank == 1 }

            VStack(spacing: 0) {
                header(phase: model.phase, count: model.entries.count)
                actionRow

                Divider()

                ScrollView {
                    VStack(spacing: 12) {
                        if model.entries.isEmpty {
                            EmptyHint { triggerPicker() }
                        } else {
                            switch model.phase {
                            case .review:
                                ForEach(Array(model.entries.enumerated()), id: \.element.id) { i, e in
                                    let binding = Binding<OfferEntry>(
                                        get: { e },
                                        set: { newValue in model.update(id: e.id) { $0 = newValue } }
                                    )
                                    ReviewCard(
                                        index: i,
                                        entry: binding,
                                        onDelete: { model.remove(id: e.id) }
                                    )
                                }
                            case .ranked:
                                TopSummaryCard(
                                    best: best,
                                    needsReviewCount: needsReviewCount,
                                    validCount: validCount
                                )
                                FilterChipRow(filter: $model.filter, ranked: ranked)
                                let visible = model.filter == .all
                                    ? ranked
                                    : ranked.filter { model.filter.matches($0.score.decision) }
                                ForEach(visible) { row in
                                    RankedCard(
                                        row: row,
                                        isBest: row.validity.isValid && row.rank == 1 && validCount > 1,
                                        onEdit: { editingEntry = row.entry },
                                        onStartTrip: { startTrip(row: row) },
                                        onDelete: { model.remove(id: row.id) },
                                        onChange: { updated in model.update(id: row.id) { $0 = updated } }
                                    )
                                }
                                if visible.isEmpty {
                                    Text("No offers match \"\(model.filter.label)\".")
                                        .foregroundStyle(.secondary)
                                        .padding(16)
                                        .frame(maxWidth: .infinity)
                                        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 16))
                                }
                            }
                            Spacer().frame(height: 40)
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 12)
                }
            }
            .navigationTitle("Batch")
            .navigationBarTitleDisplayMode(.inline)
            // PhotoPickerInvoker hosts the real .photosPicker modifier and listens for our
            // .openPhotoPicker notification so the trigger button can sit anywhere in the tree.
            .background(
                PhotoPickerInvoker(items: $photoPicker, onChange: handlePicked)
            )
            .sheet(item: $editingEntry) { entry in
                EditOfferSheet(entry: entry) { updated in
                    model.update(id: updated.id) { $0 = updated }
                }
            }
            .overlay(alignment: .center) {
                if model.ocrBusy { busyOverlay }
            }
            .overlay(alignment: .bottom) {
                if let summary = model.importSummary {
                    Text(summary)
                        .padding(12)
                        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 12))
                        .padding(.bottom, 16)
                        .onAppear {
                            Task {
                                try? await Task.sleep(nanoseconds: 2_000_000_000)
                                model.dismissImportSummary()
                            }
                        }
                }
            }
            .alert("OCR", isPresented: .constant(model.ocrError != nil), actions: {
                Button("OK") { model.dismissError() }
            }, message: {
                Text(model.ocrError ?? "")
            })
            .alert("Trip started", isPresented: $startTripAlert, actions: {
                Button("OK", role: .cancel) {}
            }, message: {
                Text("Switch to the Trips tab to manage it.")
            })
            .task { model.ensureNonEmpty() }
        }
    }

    @ViewBuilder
    private func header(phase: BatchPhase, count: Int) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(headerTitle(phase: phase, count: count))
                .font(.title.weight(.bold))
            Text(headerSubtitle(phase: phase))
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    private func headerTitle(phase: BatchPhase, count: Int) -> String {
        switch phase {
        case .review: return count > 1 ? "Review extracted offers" : "Add offer"
        case .ranked: return "Ranked offers"
        }
    }
    private func headerSubtitle(phase: BatchPhase) -> String {
        switch phase {
        case .review: return "Edit any field, then tap Rank."
        case .ranked: return "Best on top. Tap Edit on a card to tweak it."
        }
    }

    @ViewBuilder
    private var actionRow: some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                Button {
                    triggerPicker()
                } label: {
                    Label("Import screenshots", systemImage: "photo.on.rectangle.angled")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .controlSize(.large)
                .disabled(model.ocrBusy)

                Button {
                    model.addBlank()
                } label: {
                    Label("Add", systemImage: "plus")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .controlSize(.large)
            }

            switch model.phase {
            case .review:
                Button {
                    model.phase = .ranked
                } label: {
                    Label("Rank these offers", systemImage: "sparkles")
                        .frame(maxWidth: .infinity)
                        .font(.title3.weight(.semibold))
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
            case .ranked:
                HStack(spacing: 8) {
                    Button("Back to review") { model.phase = .review }
                        .buttonStyle(.bordered)
                        .controlSize(.large)
                        .frame(maxWidth: .infinity)
                    Button("Clear all", role: .destructive) {
                        model.clearAll()
                        model.ensureNonEmpty()
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.large)
                    .frame(maxWidth: .infinity)
                }
            }
        }
        .padding(.horizontal, 16)
    }

    @ViewBuilder
    private var busyOverlay: some View {
        ZStack {
            Color.black.opacity(0.25).ignoresSafeArea()
            HStack(spacing: 12) {
                ProgressView()
                Text("Reading screenshots…")
            }
            .padding(20)
            .background(.background, in: RoundedRectangle(cornerRadius: 16))
        }
    }

    private func triggerPicker() {
        // The PhotoPickerInvoker overlay opens the system picker.
        NotificationCenter.default.post(name: .openPhotoPicker, object: nil)
    }

    private func handlePicked(_ items: [PhotosPickerItem]) {
        guard !items.isEmpty else { return }
        Task {
            var images: [UIImage] = []
            for item in items {
                if let data = try? await item.loadTransferable(type: Data.self),
                   let image = UIImage(data: data) {
                    images.append(image)
                }
            }
            if !images.isEmpty {
                await model.importImages(images)
            }
            photoPicker = []
        }
    }

    private func startTrip(row: RankedRow) {
        let trip = ActiveTrip(
            pay: row.input.pay,
            shownMiles: row.input.sparkMiles,
            shownMinutes: row.input.sparkMinutes,
            stops: row.input.stops,
            orderType: row.input.orderType.isEmpty ? "Delivery" : row.input.orderType,
            decisionScore: row.score.score,
            startTimestamp: Date(),
            odometerStart: nil
        )
        activeStore.start(trip)
        startTripAlert = true
    }
}

struct FilterChipRow: View {
    @Binding var filter: RankFilter
    let ranked: [RankedRow]

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(RankFilter.allCases) { f in
                    let count = f == .all
                        ? ranked.count
                        : ranked.filter { f.matches($0.score.decision) }.count
                    Button {
                        filter = f
                    } label: {
                        Text("\(f.label) · \(count)")
                            .font(.subheadline.weight(.semibold))
                            .padding(.horizontal, 12).padding(.vertical, 6)
                            .background(filter == f ? Color.accentColor.opacity(0.2) : Color(.tertiarySystemBackground), in: Capsule())
                            .foregroundStyle(filter == f ? Color.accentColor : .primary)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

struct EmptyHint: View {
    let onPickImages: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("No offers yet").font(.title3.weight(.semibold))
            Text("Tap Import to pick one or many Spark offer screenshots.")
                .foregroundStyle(.secondary)
            Button {
                onPickImages()
            } label: {
                Label("Import screenshots", systemImage: "photo.on.rectangle.angled")
            }
            .buttonStyle(.bordered)
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))
    }
}

extension Notification.Name {
    static let openPhotoPicker = Notification.Name("OpenPhotoPicker")
}

/// Bridges a programmatic "open picker" notification into a real `.photosPicker` modifier.
/// Avoids the awkward "hidden" picker pattern by embedding a real Button that we trigger via
/// the notification.
struct PhotoPickerInvoker: View {
    @Binding var items: [PhotosPickerItem]
    let onChange: ([PhotosPickerItem]) -> Void
    @State private var isPresented = false

    var body: some View {
        EmptyView()
            .photosPicker(
                isPresented: $isPresented,
                selection: $items,
                maxSelectionCount: 10,
                selectionBehavior: .ordered,
                matching: .images
            )
            .onReceive(NotificationCenter.default.publisher(for: .openPhotoPicker)) { _ in
                isPresented = true
            }
            .onChange(of: items) { _, newValue in
                if !newValue.isEmpty {
                    onChange(newValue)
                }
            }
    }
}
