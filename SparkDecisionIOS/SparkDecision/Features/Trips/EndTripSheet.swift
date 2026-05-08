import SwiftUI

struct EndTripSheet: View {
    let startTimestamp: Date
    let odoStart: Double?
    let initialGasPrice: Double
    let onSave: (Double?, Double, Bool, String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var odoEnd: String = ""
    @State private var gasPrice: String
    @State private var worth: Bool = true
    @State private var notes: String = ""

    init(
        startTimestamp: Date,
        odoStart: Double?,
        initialGasPrice: Double,
        onSave: @escaping (Double?, Double, Bool, String) -> Void
    ) {
        self.startTimestamp = startTimestamp
        self.odoStart = odoStart
        self.initialGasPrice = initialGasPrice
        self.onSave = onSave
        _gasPrice = State(initialValue: String(format: "%.2f", initialGasPrice))
    }

    var elapsedMin: Int {
        max(Int(Date().timeIntervalSince(startTimestamp) / 60), 0)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("\(elapsedMin) actual minutes").font(.headline)
                }
                Section("Distance") {
                    LabeledNumberField(
                        label: odoStart != nil
                            ? "Odometer end (start was \(String(format: "%.1f", odoStart!)))"
                            : "Odometer end (optional)",
                        text: $odoEnd
                    )
                }
                Section("Cost & rating") {
                    LabeledNumberField(label: "Gas price ($/gal)", text: $gasPrice)
                    Toggle("Worth it?", isOn: $worth)
                }
                Section("Notes") {
                    TextField("Anything to remember about this trip", text: $notes, axis: .vertical)
                        .lineLimit(3, reservesSpace: true)
                }
            }
            .navigationTitle("End Trip")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(Double(odoEnd), Double(gasPrice) ?? initialGasPrice, worth, notes)
                        dismiss()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
