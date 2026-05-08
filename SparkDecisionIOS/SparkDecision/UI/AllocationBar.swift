import SwiftUI

/// Compact horizontal stacked-bar visualization of an `Allocation`. Each segment is sized in
/// proportion to its dollar value relative to gross pay; tiny slices get a 2% floor so they're
/// still visible. Restrained Material-3-ish styling — readable in dark mode.
struct AllocationBar: View {
    let allocation: Allocation
    @Environment(\.decisionPalette) private var palette

    private struct Segment: Identifiable {
        let id = UUID()
        let label: String
        let value: Double
        let fill: Color
    }

    var body: some View {
        let segments = buildSegments()
        if segments.isEmpty {
            EmptyView()
        } else {
            let gross = max(allocation.grossPay, 0.01)
            let raw = segments.map { min(max($0.value / gross, 0), 1) }
            let withFloor = raw.map { max($0, 0.02) }
            let total = withFloor.reduce(0, +)
            let weights = withFloor.map { $0 / total }

            GeometryReader { geo in
                HStack(spacing: 0) {
                    ForEach(Array(segments.enumerated()), id: \.element.id) { idx, seg in
                        Rectangle()
                            .fill(seg.fill)
                            .frame(width: geo.size.width * weights[idx])
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 7))
            }
            .frame(height: 14)
        }
    }

    private func buildSegments() -> [Segment] {
        var out: [Segment] = []
        let gas = max(allocation.gasReserve, 0)
        let car = max(allocation.carReserve, 0)
        let tax = max(allocation.taxReserve, 0)
        let safe = max(allocation.safeToSpendProfit, 0)
        if gas > 0  { out.append(Segment(label: "Gas",  value: gas,  fill: palette.maybeBg)) }
        if car > 0  { out.append(Segment(label: "Car",  value: car,  fill: palette.reviewBg)) }
        if tax > 0  { out.append(Segment(label: "Tax",  value: tax,  fill: palette.rejectBg)) }
        if safe > 0 { out.append(Segment(label: "Safe", value: safe, fill: palette.acceptBg)) }
        if allocation.safeToSpendProfit < 0 {
            out.append(Segment(label: "Loss", value: -allocation.safeToSpendProfit, fill: palette.rejectBg))
        }
        return out
    }
}

/// Full "Where this payout should go" block — bar + per-bucket lines.
struct AllocationBlock: View {
    let allocation: Allocation
    @Environment(\.decisionPalette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Where this payout should go")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)

            AllocationBar(allocation: allocation)

            AllocationLine(label: "Gas reserve", value: allocation.gasReserve, swatch: palette.maybeBg)
            AllocationLine(label: "Car maintenance reserve", value: allocation.carReserve, swatch: palette.reviewBg)
            if allocation.taxReserve > 0 {
                AllocationLine(label: "Tax reserve", value: allocation.taxReserve, swatch: palette.rejectBg)
            }
            AllocationLine(
                label: "Safe-to-spend profit",
                value: allocation.safeToSpendProfit,
                swatch: palette.acceptBg,
                emphasize: true
            )
        }
    }
}

private struct AllocationLine: View {
    let label: String
    let value: Double
    let swatch: Color
    var emphasize: Bool = false

    var body: some View {
        HStack(spacing: 8) {
            RoundedRectangle(cornerRadius: 3)
                .fill(swatch)
                .frame(width: 10, height: 10)
            Text(label)
                .font(.subheadline)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(Fmt.money(value))
                .font(emphasize ? .headline : .subheadline)
        }
    }
}
