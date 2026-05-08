import SwiftUI

struct LabeledNumberField: View {
    let label: String
    @Binding var text: String
    var decimal: Bool = true

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
            TextField(label, text: $text)
                .keyboardType(decimal ? .decimalPad : .numberPad)
                .textFieldStyle(.roundedBorder)
                .font(.title3)
        }
    }
}

struct LabeledTextField: View {
    let label: String
    @Binding var text: String
    var placeholder: String = ""
    var lineLimit: Int? = 1

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
            TextField(placeholder.isEmpty ? label : placeholder, text: $text, axis: lineLimit == 1 ? .horizontal : .vertical)
                .textFieldStyle(.roundedBorder)
        }
    }
}

struct ToggleRow: View {
    let label: String
    @Binding var on: Bool

    var body: some View {
        Toggle(isOn: $on) {
            Text(label)
        }
        .toggleStyle(.switch)
    }
}

struct MetricLabelValue: View {
    let label: String
    let value: String

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(2)
                .minimumScaleFactor(0.8)
            Text(value)
                .font(.title3.weight(.semibold))
                .foregroundStyle(.primary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
