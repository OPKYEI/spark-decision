import Foundation
import Observation
import UIKit

@Observable
@MainActor
final class BatchModel {
    var entries: [OfferEntry] = []
    var phase: BatchPhase = .review
    var filter: RankFilter = .all
    var ocrBusy: Bool = false
    var ocrError: String?
    var importSummary: String?

    private let settings = SettingsStore.shared

    func ensureNonEmpty() {
        if entries.isEmpty { addBlank() }
    }

    func addBlank() {
        var e = OfferEntry()
        e.roundTrip = settings.settings.defaultRoundTrip
        e.extraMinutes = String(settings.settings.defaultExtraShoppingMinutes)
        entries.append(e)
        phase = .review
    }

    func update(id: UUID, _ transform: (inout OfferEntry) -> Void) {
        guard let idx = entries.firstIndex(where: { $0.id == id }) else { return }
        var e = entries[idx]
        transform(&e)
        entries[idx] = e
    }

    func remove(id: UUID) {
        entries.removeAll { $0.id == id }
    }

    func clearAll() {
        entries = []
    }

    /// OCR a batch of UIImages, merge into entries, dedupe.
    func importImages(_ images: [UIImage]) async {
        guard !images.isEmpty else { return }
        ocrBusy = true
        ocrError = nil
        defer { ocrBusy = false }

        var newEntries: [OfferEntry] = []
        var failed = 0
        let extraShoppingMin = settings.settings.defaultExtraShoppingMinutes
        let roundTrip = settings.settings.defaultRoundTrip

        for image in images {
            do {
                let parsed = try await OfferOCR.extract(from: image)
                for p in parsed {
                    newEntries.append(buildEntry(from: p, extraShoppingMin: extraShoppingMin, roundTrip: roundTrip))
                }
            } catch {
                failed += 1
            }
        }

        guard !newEntries.isEmpty else {
            ocrError = failed == images.count
                ? "OCR failed on all \(images.count) images."
                : "No offer cards detected in \(images.count) image(s). Try cropping to just the offers."
            return
        }

        // If the only existing entry is a single blank, replace it.
        let isJustBlank = entries.count == 1 &&
            entries[0].pay.isEmpty && entries[0].sparkMiles.isEmpty && entries[0].sparkMinutes.isEmpty
        let base = isJustBlank ? [] : entries
        entries = mergeDedup(base: base, incoming: newEntries)
        phase = .review

        var summary = "Imported \(newEntries.count) " + (newEntries.count == 1 ? "offer" : "offers")
        if images.count > 1 { summary += " from \(images.count) screenshots" }
        if failed > 0 { summary += " · \(failed) image(s) failed" }
        importSummary = summary
    }

    func dismissError() { ocrError = nil }
    func dismissImportSummary() { importSummary = nil }
    func toggleExpanded(id: UUID) {
        // Used by the inline-edit affordance in RankedCard; we surface the editor as a sheet
        // instead, so this is currently a no-op that stays for API compatibility.
    }

    private func buildEntry(from p: ParsedOffer, extraShoppingMin: Int, roundTrip: Bool) -> OfferEntry {
        let isShopping = p.orderType?.range(of: "Shopping", options: .caseInsensitive) != nil
        var e = OfferEntry()
        e.pay = p.pay.map { String(format: "%.2f", $0) } ?? ""
        e.stops = p.stops.map(String.init) ?? "1"
        e.sparkMiles = p.miles.map { String(format: "%.1f", $0) } ?? ""
        e.sparkMinutes = p.minutes.map(String.init) ?? ""
        e.extraMinutes = String(isShopping ? extraShoppingMin : 0)
        e.orderType = p.orderType ?? ""
        e.shopping = isShopping
        e.roundTrip = roundTrip
        return e
    }

    private func mergeDedup(base: [OfferEntry], incoming: [OfferEntry]) -> [OfferEntry] {
        var seen = Set(base.map(\.dedupeKey))
        var result = base
        for e in incoming {
            // Only dedupe when the identity tuple is meaningful (pay + at least one of miles/min).
            let identityComplete = !e.pay.isEmpty && (!e.sparkMiles.isEmpty || !e.sparkMinutes.isEmpty)
            if identityComplete && seen.contains(e.dedupeKey) { continue }
            if identityComplete { seen.insert(e.dedupeKey) }
            result.append(e)
        }
        return result
    }
}

/// Computed ranked row used by the Batch screen.
struct RankedRow: Identifiable, Equatable {
    let id: UUID
    let rank: Int
    let entry: OfferEntry
    let input: OfferInput
    let metrics: OfferMetrics
    let score: ScoreResult
    let validity: OfferValidity
    let ocrStatus: OcrStatus
    let allocation: Allocation
}

extension BatchModel {
    /// Build the ranked list. Valid offers come first, sorted by score then $/mile.
    /// Invalid offers (NEEDS REVIEW) go to the bottom with rank=0; they never get #1 BEST.
    func computeRanked(settings: AppSettings, calibration: Calibration = .none) -> [RankedRow] {
        let computed: [(OfferEntry, OfferInput, OfferMetrics, ScoreResult, OfferValidity, OcrStatus, Allocation)] = entries.map { e in
            let input = e.toInput()
            let v = input.validity()
            let m = input.metrics(settings: settings, calibration: calibration)
            let s = scoreBatch(input, m)
            let o = input.ocrStatus()
            let a = allocationFor(metrics: m, settings: settings)
            return (e, input, m, s, v, o, a)
        }
        let valid = computed.filter { $0.4.isValid }
            .sorted { lhs, rhs in
                if lhs.3.score != rhs.3.score { return lhs.3.score > rhs.3.score }
                return lhs.2.payPerMile > rhs.2.payPerMile
            }
        let invalid = computed.filter { !$0.4.isValid }

        var out: [RankedRow] = []
        for (i, q) in valid.enumerated() {
            out.append(RankedRow(
                id: q.0.id, rank: i + 1, entry: q.0, input: q.1,
                metrics: q.2, score: q.3, validity: q.4, ocrStatus: q.5, allocation: q.6
            ))
        }
        for q in invalid {
            out.append(RankedRow(
                id: q.0.id, rank: 0, entry: q.0, input: q.1,
                metrics: q.2, score: q.3, validity: q.4, ocrStatus: q.5, allocation: q.6
            ))
        }
        return out
    }
}
