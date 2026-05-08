import SwiftUI

/// Manual entry for a trip the driver completed without using the in-app timer (e.g. forgot
/// to tap Start, or back-filling).
struct AddCompletedTripSheet: View {
    @Environment(\.dismiss) private var dismiss
    let initialGasPrice: Double
    /// pay, actualMiles, actualMinutes, gasPrice, orderType, worthIt, notes
    let onSave: (Double, Double?, Int, Double, String, Bool, String) -> Void

    @State private var pay: String = ""
    @State private var miles: String = ""
    @State private var mins: String = ""
    @State private var gasPrice: String
    @State private var orderType: String = "Delivery"
    @State private var worth: Bool = true
    @State private var notes: String = ""

    init(
        initialGasPrice: Double,
        onSave: @escaping (Double, Double?, Int, Double, String, Bool, String) -> Void
    ) {
        self.initialGasPrice = initialGasPrice
        self.onSave = onSave
        _gasPrice = State(initialValue: String(format: "%.2f", initialGasPrice))
    }

    private var canSave: Bool {
        (Double(pay) ?? 0) > 0 && (Int(mins) ?? 0) > 0
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Trip") {
                    LabeledNumberField(label: "Pay ($)", text: $pay)
                    LabeledNumberField(label: "Actual miles", text: $miles)
                    LabeledNumberField(label: "Actual minutes", text: $mins, decimal: false)
                }
                Section("Cost & rating") {
                    LabeledNumberField(label: "Gas price ($/gal)", text: $gasPrice)
                    LabeledTextField(label: "Order type", text: $orderType, placeholder: "Delivery / Shopping / …")
                    Toggle("Worth it?", isOn: $worth)
                }
                Section("Notes") {
                    TextField("Anything to remember", text: $notes, axis: .vertical)
                        .lineLimit(3, reservesSpace: true)
                }
            }
            .navigationTitle("Add completed trip")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(
                            Double(pay) ?? 0,
                            Double(miles),
                            Int(mins) ?? 0,
                            Double(gasPrice) ?? initialGasPrice,
                            orderType.isEmpty ? "Delivery" : orderType,
                            worth,
                            notes
                        )
                        dismiss()
                    }
                    .fontWeight(.semibold)
                    .disabled(!canSave)
                }
            }
        }
    }
}
