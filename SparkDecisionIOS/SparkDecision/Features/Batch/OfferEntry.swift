import Foundation

/// String-backed offer fields so empty inputs render correctly. Converted to OfferInput at
/// compute time. Stable id so list reorders don't lose focus.
struct OfferEntry: Identifiable, Equatable {
    let id: UUID
    var pay: String = ""
    var stops: String = "1"
    var sparkMiles: String = ""
    var sparkMinutes: String = ""
    var extraMinutes: String = "0"
    var orderType: String = ""
    var shopping: Bool = false
    var heavy: Bool = false
    var apartment: Bool = false
    var badWeather: Bool = false
    var roundTrip: Bool = true

    init(id: UUID = UUID()) { self.id = id }

    func toInput() -> OfferInput {
        OfferInput(
            pay: Double(pay) ?? 0,
            stops: Int(stops) ?? 1,
            sparkMiles: Double(sparkMiles) ?? 0,
            sparkMinutes: Int(sparkMinutes) ?? 0,
            extraMinutes: Int(extraMinutes) ?? 0,
            orderType: orderType,
            shopping: shopping,
            heavy: heavy,
            apartment: apartment,
            badWeather: badWeather,
            roundTrip: roundTrip
        )
    }

    /// Identity tuple used to dedupe OCR results across multiple screenshots.
    var dedupeKey: String {
        "\(pay.trimmingCharacters(in: .whitespaces))|" +
        "\(sparkMiles.trimmingCharacters(in: .whitespaces))|" +
        "\(sparkMinutes.trimmingCharacters(in: .whitespaces))|" +
        "\(stops.trimmingCharacters(in: .whitespaces))"
    }
}

enum BatchPhase: String, CaseIterable {
    case review, ranked
}

enum RankFilter: String, CaseIterable, Identifiable {
    case all, accept, maybe, reject, needsReview

    var id: String { rawValue }
    var label: String {
        switch self {
        case .all: return "All"
        case .accept: return "Accept"
        case .maybe: return "Maybe"
        case .reject: return "Reject"
        case .needsReview: return "Needs review"
        }
    }
    func matches(_ d: Decision) -> Bool {
        switch self {
        case .all: return true
        case .accept: return d == .accept
        case .maybe: return d == .maybe
        case .reject: return d == .reject
        case .needsReview: return d == .needsReview
        }
    }
}
