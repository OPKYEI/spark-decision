import SwiftUI

enum ChipKind { case good, warn, neutral }

struct WarningChip: Identifiable {
    let id = UUID()
    let label: String
    let kind: ChipKind
}

/// Builds the chip list for a single ranked row. Capped at 6 so cards stay readable.
func buildWarningChips(
    input: OfferInput,
    metrics: OfferMetrics,
    validity: OfferValidity,
    decision: Decision,
    isBest: Bool,
    ocrStatus: OcrStatus
) -> [WarningChip] {
    var out: [WarningChip] = []

    if !validity.isValid {
        out.append(WarningChip(label: "Needs OCR review", kind: .warn))
        if validity.missing.contains("miles") { out.append(WarningChip(label: "Missing miles", kind: .warn)) }
        if validity.missing.contains("minutes") { out.append(WarningChip(label: "Missing minutes", kind: .warn)) }
        return out
    }

    // Soft OCR warning — still ranked, but the user should double-check before trusting metrics.
    if ocrStatus == .checkOcr {
        out.append(WarningChip(label: "Check OCR", kind: .warn))
    }

    if isBest && decision == .accept { out.append(WarningChip(label: "Best value", kind: .good)) }
    if metrics.payPerMile >= 1.5 { out.append(WarningChip(label: "Good $/mile", kind: .good)) }
    if metrics.payPerMile > 0 && metrics.payPerMile <= 1.0 && input.pay > 0 {
        out.append(WarningChip(label: "Low $/mile", kind: .warn))
    }
    if metrics.conservativeProfit < 5 && metrics.conservativeProfit >= 0 {
        out.append(WarningChip(label: "Low profit", kind: .warn))
    }
    if metrics.realMiles > 25 { out.append(WarningChip(label: "High miles", kind: .warn)) }
    else if metrics.realMiles > 15 { out.append(WarningChip(label: "Long route", kind: .warn)) }

    if input.shopping { out.append(WarningChip(label: "Shopping", kind: .neutral)) }
    if input.heavy { out.append(WarningChip(label: "Heavy", kind: .neutral)) }
    if input.apartment { out.append(WarningChip(label: "Apartment", kind: .neutral)) }
    if input.badWeather { out.append(WarningChip(label: "Bad weather", kind: .neutral)) }

    return Array(out.prefix(6))
}

struct WarningChipsView: View {
    let chips: [WarningChip]
    @Environment(\.decisionPalette) private var palette

    var body: some View {
        if chips.isEmpty {
            EmptyView()
        } else {
            FlowLayout(spacing: 6, runSpacing: 6) {
                ForEach(chips) { chip in
                    Text(chip.label)
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 4)
                        .background(bg(for: chip.kind), in: Capsule())
                        .foregroundStyle(fg(for: chip.kind))
                }
            }
        }
    }

    private func bg(for kind: ChipKind) -> Color {
        switch kind {
        case .good: return palette.acceptBg
        case .warn: return palette.maybeBg
        case .neutral: return Color(.tertiarySystemBackground)
        }
    }
    private func fg(for kind: ChipKind) -> Color {
        switch kind {
        case .good: return palette.onAccept
        case .warn: return palette.onMaybe
        case .neutral: return Color(.label)
        }
    }
}

/// Wrapping flow layout — built on iOS 16's Layout protocol. Children flow left-to-right and
/// wrap to the next row when they overflow the proposed width.
struct FlowLayout: Layout {
    var spacing: CGFloat = 6
    var runSpacing: CGFloat = 6

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        let rows = arrange(subviews: subviews, maxWidth: maxWidth)
        let height = rows.reduce(CGFloat.zero) { $0 + $1.height } + CGFloat(max(rows.count - 1, 0)) * runSpacing
        let width = rows.map(\.width).max() ?? 0
        return CGSize(width: min(width, maxWidth), height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let rows = arrange(subviews: subviews, maxWidth: bounds.width)
        var y = bounds.minY
        for row in rows {
            var x = bounds.minX
            for item in row.items {
                let size = item.sizeThatFits(.unspecified)
                item.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + runSpacing
        }
    }

    private struct Row {
        var items: [LayoutSubviews.Element] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    private func arrange(subviews: Subviews, maxWidth: CGFloat) -> [Row] {
        var rows: [Row] = []
        var current = Row()
        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            let projected = current.width + (current.items.isEmpty ? 0 : spacing) + size.width
            if !current.items.isEmpty && projected > maxWidth {
                rows.append(current)
                current = Row()
            }
            current.items.append(subview)
            current.width += size.width + (current.items.count > 1 ? spacing : 0)
            current.height = max(current.height, size.height)
        }
        if !current.items.isEmpty { rows.append(current) }
        return rows
    }
}
