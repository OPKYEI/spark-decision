import SwiftUI

struct TopSummaryCard: View {
    let best: RankedRow?
    let needsReviewCount: Int
    let validCount: Int

    @Environment(\.decisionPalette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if validCount == 0 {
                Text("No valid offers yet").font(.headline)
                Text("Fix OCR fields to rank.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            } else if let best = best {
                Text("BEST OFFER")
                    .font(.caption.weight(.bold))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 3)
                    .background(palette.bestAccent, in: Capsule())
                    .foregroundStyle(.white)

                Text(
                    [
                        Fmt.money(best.input.pay),
                        "\(Fmt.money(best.metrics.payPerMile))/mi",
                        Fmt.rate(best.metrics.payPerHour),
                        "Profit \(Fmt.money(best.metrics.conservativeProfit))"
                    ].joined(separator: " · ")
                )
                .font(.title3.weight(.bold))

                Text(best.score.reason)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }

            if needsReviewCount > 0 {
                let plural = needsReviewCount == 1 ? "offer needs" : "offers need"
                let suffix = needsReviewCount == 1 ? "was" : "were"
                Text("\(needsReviewCount) \(plural) review and \(suffix) excluded from ranking.")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(palette.onMaybe)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))
        .overlay(
            RoundedRectangle(cornerRadius: 20)
                .strokeBorder(validCount > 0 ? palette.bestAccent : Color.clear, lineWidth: 2)
        )
    }
}
