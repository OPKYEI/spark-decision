import SwiftUI

/// Modal sheet that lets the user correct an offer's fields without leaving the ranked list.
struct EditOfferSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var working: OfferEntry
    let onSave: (OfferEntry) -> Void

    init(entry: OfferEntry, onSave: @escaping (OfferEntry) -> Void) {
        self._working = State(initialValue: entry)
        self.onSave = onSave
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                OfferEditor(entry: $working)
                    .padding(16)
            }
            .navigationTitle("Edit offer")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(working)
                        dismiss()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
