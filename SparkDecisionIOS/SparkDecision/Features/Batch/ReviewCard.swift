import SwiftUI

/// Card used during the Review phase: editable form, header summarizes the parsed values so
/// the user can scan a stack of cards quickly and see which need correction.
struct ReviewCard: View {
    let index: Int
    @Binding var entry: OfferEntry
    let onDelete: () -> Void

    @Environment(\.decisionPalette) private var palette

    var body: some View {
        let validity = entry.toInput().validity()
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Offer \(index + 1)").font(.title3.weight(.semibold))
                if let pay = Double(entry.pay), pay > 0 {
                    Text("· \(Fmt.money(pay))").foregroundStyle(.secondary)
                }
                if !entry.orderType.isEmpty {
                    Text("· \(entry.orderType)").font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                Button(role: .destructive) { onDelete() } label: {
                    Image(systemName: "trash")
                }
                .buttonStyle(.borderless)
            }

            if !validity.isValid {
                Text("Needs review · missing \(validity.missing.joined(separator: ", "))")
                    .font(.caption.weight(.semibold))
                    .padding(.horizontal, 12).padding(.vertical, 6)
                    .background(palette.maybeBg, in: RoundedRectangle(cornerRadius: 10))
                    .foregroundStyle(palette.onMaybe)
            }

            OfferEditor(entry: $entry)
        }
        .padding(16)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))
    }
}
