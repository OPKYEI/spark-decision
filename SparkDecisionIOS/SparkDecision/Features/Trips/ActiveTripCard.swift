import SwiftUI

struct ActiveTripCard: View {
    let trip: ActiveTrip
    @Binding var odoStartText: String
    let onCancel: () -> Void
    let onEnd: () -> Void
    let onSetOdoStart: (Double?) -> Void

    @State private var elapsed: TimeInterval = 0
    private let timer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    @Environment(\.decisionPalette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("ACTIVE TRIP").font(.caption.weight(.bold))
                Spacer()
                Text(formatElapsed(elapsed)).font(.title2.weight(.semibold))
                    .monospacedDigit()
            }
            Text("\(trip.orderType.isEmpty ? "Delivery" : trip.orderType) · \(Fmt.money(trip.pay))")
                .font(.headline)

            LabeledNumberField(
                label: "Odometer start (optional)",
                text: $odoStartText
            )
            .onChange(of: odoStartText) { _, new in
                onSetOdoStart(Double(new))
            }

            HStack(spacing: 8) {
                Button("Cancel") { onCancel() }
                    .buttonStyle(.bordered)
                    .controlSize(.large)
                    .frame(maxWidth: .infinity)
                Button {
                    onEnd()
                } label: {
                    Label("End Trip", systemImage: "stop.fill").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .tint(.red)
                .controlSize(.large)
            }
        }
        .padding(16)
        .background(palette.acceptBg, in: RoundedRectangle(cornerRadius: 20))
        .foregroundStyle(palette.onAccept)
        .onAppear { elapsed = Date().timeIntervalSince(trip.startTimestamp) }
        .onReceive(timer) { _ in elapsed = Date().timeIntervalSince(trip.startTimestamp) }
    }

    private func formatElapsed(_ seconds: TimeInterval) -> String {
        let total = max(Int(seconds), 0)
        let h = total / 3600
        let m = (total % 3600) / 60
        let s = total % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%d:%02d", m, s)
    }
}
