import SwiftUI

/// Editable form for one offer. Used inside both ReviewCard and EditOfferSheet.
struct OfferEditor: View {
    @Binding var entry: OfferEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                LabeledNumberField(label: "Pay ($)", text: $entry.pay)
                LabeledNumberField(label: "Stops", text: $entry.stops, decimal: false)
            }
            HStack(spacing: 10) {
                LabeledNumberField(label: "Spark miles", text: $entry.sparkMiles)
                LabeledNumberField(label: "Spark minutes", text: $entry.sparkMinutes, decimal: false)
            }
            HStack(spacing: 10) {
                LabeledNumberField(label: "Extra min", text: $entry.extraMinutes, decimal: false)
                LabeledTextField(label: "Order type", text: $entry.orderType, placeholder: "Shopping / Curbside / …")
            }

            Text("Conditions").font(.subheadline.weight(.semibold)).padding(.top, 4)
            ToggleRow(label: "Round-trip miles (Spark × 2)", on: $entry.roundTrip)
            ToggleRow(label: "Shopping order", on: $entry.shopping)
            ToggleRow(label: "Heavy or many items", on: $entry.heavy)
            ToggleRow(label: "Apartment / confusing drop-off", on: $entry.apartment)
            ToggleRow(label: "Bad weather / night", on: $entry.badWeather)
        }
    }
}
