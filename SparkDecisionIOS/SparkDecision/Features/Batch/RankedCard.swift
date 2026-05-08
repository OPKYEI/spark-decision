import SwiftUI

/// Compact ranked offer card. Best card gets a 2pt accent border + BEST pill.
/// Invalid (NEEDS REVIEW) suppresses metrics and offers a "Fix OCR" CTA instead of Start Trip.
struct RankedCard: View {
    let row: RankedRow
    let isBest: Bool
    let onEdit: () -> Void
    let onStartTrip: () -> Void
    let onDelete: () -> Void
    /// Mutates the underlying entry (used by the inline quick-adjust chips so the metrics row
    /// recomputes immediately without going through the Edit sheet).
    let onChange: (OfferEntry) -> Void

    @Environment(\.decisionPalette) private var palette

    var body: some View {
        let valid = row.validity.isValid
        let payValue = Double(row.entry.pay) ?? 0
        let extra = Int(row.entry.extraMinutes) ?? 0
        let chips = buildWarningChips(
            input: row.input,
            metrics: row.metrics,
            validity: row.validity,
            decision: row.score.decision,
            isBest: isBest,
            ocrStatus: row.ocrStatus
        )

        VStack(alignment: .leading, spacing: 10) {
            // Header: rank + BEST badge — pill on the right.
            HStack(alignment: .center) {
                Text(valid ? "#\(row.rank)" : "—")
                    .font(.title2.weight(.bold))
                if isBest {
                    Text("BEST")
                        .font(.caption.weight(.heavy))
                        .padding(.horizontal, 10).padding(.vertical, 3)
                        .background(palette.bestAccent, in: Capsule())
                        .foregroundStyle(.white)
                }
                Spacer()
                DecisionPill(decision: row.score.decision)
            }

            // Headline pay
            Text(payValue > 0 ? Fmt.money(payValue) : "--")
                .font(.system(size: 36, weight: .bold))

            // Routes
            RouteLine(
                label: "Spark route",
                miles: Double(row.entry.sparkMiles) ?? 0,
                minutes: Int(row.entry.sparkMinutes) ?? 0,
                stops: Int(row.entry.stops) ?? 0,
                showStops: true,
                isValid: !row.validity.missing.contains("miles") && !row.validity.missing.contains("minutes")
            )
            if valid {
                RouteLine(
                    label: "Estimated real",
                    miles: row.metrics.realMiles,
                    minutes: row.metrics.totalMinutes,
                    stops: 0,
                    showStops: false,
                    isValid: true
                )
            }

            // Make extra-time additions explicit so the user sees why "estimated real" is bigger.
            if valid && extra > 0 {
                Text("Includes +\(extra) min shopping/wait")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }

            // One-line reason
            Text(row.score.reason)
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .lineLimit(2)

            Divider()

            // Metrics grid — Cash after gas + Profit after vehicle cost on the second row.
            HStack(alignment: .top, spacing: 16) {
                MetricLabelValue(label: "$ / mile", value: Fmt.moneyOrDash(row.metrics.payPerMile, valid: valid))
                MetricLabelValue(label: "$ / hour", value: Fmt.rateOrDash(row.metrics.payPerHour, valid: valid))
            }
            HStack(alignment: .top, spacing: 16) {
                MetricLabelValue(label: "Cash after gas", value: Fmt.moneyOrDash(row.metrics.cashAfterGas, valid: valid))
                MetricLabelValue(label: "Profit after vehicle cost", value: Fmt.moneyOrDash(row.metrics.conservativeProfit, valid: valid))
            }

            // Payout allocation — only when we have real numbers to split.
            if valid {
                Divider()
                AllocationBlock(allocation: row.allocation)
            }

            WarningChipsView(chips: chips)

            // Compact in-card chips for the most common driver corrections — only when valid.
            if valid {
                QuickAdjustRow(entry: row.entry, onChange: onChange)
            }

            ActionRow(
                decision: row.score.decision,
                isBest: isBest,
                isValid: valid,
                onStartTrip: onStartTrip,
                onEdit: onEdit,
                onDelete: onDelete
            )
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 20))
        .overlay(
            RoundedRectangle(cornerRadius: 20)
                .strokeBorder(isBest ? palette.bestAccent : Color.clear, lineWidth: 2)
        )
    }
}

private struct RouteLine: View {
    let label: String
    let miles: Double
    let minutes: Int
    let stops: Int
    let showStops: Bool
    let isValid: Bool

    var body: some View {
        HStack {
            Text(label).font(.caption.weight(.semibold)).foregroundStyle(.secondary)
            Spacer()
            Text(buildText())
                .font(.body.weight(.semibold))
                .foregroundStyle(isValid ? .primary : .secondary)
        }
    }

    private func buildText() -> String {
        var parts: [String] = []
        parts.append(miles > 0 ? Fmt.miles(miles) : "-- mi")
        parts.append(minutes > 0 ? Fmt.minutes(minutes) : "-- min")
        if showStops {
            parts.append(stops > 0 ? Fmt.stops(stops) : "-- stops")
        }
        return parts.joined(separator: " · ")
    }
}

/// Inline quick-adjust chips — driver-friendly one-tap mutations for the most common
/// corrections. Tapping recomputes the metrics row above without leaving the card.
private struct QuickAdjustRow: View {
    let entry: OfferEntry
    let onChange: (OfferEntry) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                Chip(label: "+5 min", on: false) { addMinutes(5) }
                Chip(label: "+10 min", on: false) { addMinutes(10) }
                Chip(label: "Heavy", on: entry.heavy) {
                    var e = entry; e.heavy.toggle(); onChange(e)
                }
                Chip(label: "Apt", on: entry.apartment) {
                    var e = entry; e.apartment.toggle(); onChange(e)
                }
                Chip(label: "Weather", on: entry.badWeather) {
                    var e = entry; e.badWeather.toggle(); onChange(e)
                }
            }
        }
    }

    private func addMinutes(_ delta: Int) {
        let current = Int(entry.extraMinutes) ?? 0
        var e = entry
        e.extraMinutes = String(current + delta)
        onChange(e)
    }
}

private struct Chip: View {
    let label: String
    let on: Bool
    let onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            Text(label)
                .font(.caption.weight(.semibold))
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(on ? Color.accentColor : Color(.tertiarySystemBackground), in: Capsule())
                .foregroundStyle(on ? Color.white : Color.primary)
        }
        .buttonStyle(.plain)
    }
}

/// Action row tuned by decision state.
private struct ActionRow: View {
    let decision: Decision
    let isBest: Bool
    let isValid: Bool
    let onStartTrip: () -> Void
    let onEdit: () -> Void
    let onDelete: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            switch (isValid, decision) {
            case (false, _):
                Button {
                    onEdit()
                } label: {
                    Label("Fix OCR", systemImage: "exclamationmark.triangle")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                deleteButton
            case (_, .reject):
                editButton
                Button("Start anyway") { onStartTrip() }
                    .buttonStyle(.bordered)
                    .frame(maxWidth: .infinity)
                deleteButton
            case (_, .accept) where isBest:
                Button {
                    onStartTrip()
                } label: {
                    Label("Start Trip", systemImage: "play.fill")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                editButton
                deleteButton
            case (_, .accept):
                Button {
                    onStartTrip()
                } label: {
                    Label("Start Trip", systemImage: "play.fill")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .tint(.accentColor)
                editButton
                deleteButton
            default:
                editButton
                Button("Start Trip") { onStartTrip() }
                    .buttonStyle(.bordered)
                    .frame(maxWidth: .infinity)
                deleteButton
            }
        }
    }

    private var editButton: some View {
        Button {
            onEdit()
        } label: {
            Label("Edit", systemImage: "pencil").frame(maxWidth: .infinity)
        }
        .buttonStyle(.bordered)
    }

    private var deleteButton: some View {
        Button(role: .destructive) {
            onDelete()
        } label: {
            Image(systemName: "trash")
        }
        .buttonStyle(.bordered)
    }
}
