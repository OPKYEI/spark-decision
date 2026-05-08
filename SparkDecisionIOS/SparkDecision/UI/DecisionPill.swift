import SwiftUI

struct DecisionPill: View {
    let decision: Decision
    @Environment(\.decisionPalette) private var palette

    var body: some View {
        let (bg, fg, label) = colors(for: decision)
        Text(label)
            .font(.caption.weight(.semibold))
            .padding(.horizontal, 12)
            .padding(.vertical, 4)
            .background(bg, in: Capsule())
            .foregroundStyle(fg)
    }

    private func colors(for decision: Decision) -> (Color, Color, String) {
        switch decision {
        case .accept: return (palette.acceptBg, palette.onAccept, "ACCEPT")
        case .maybe: return (palette.maybeBg, palette.onMaybe, "MAYBE")
        case .reject: return (palette.rejectBg, palette.onReject, "REJECT")
        case .needsReview: return (palette.reviewBg, palette.onReview, "NEEDS REVIEW")
        }
    }
}
