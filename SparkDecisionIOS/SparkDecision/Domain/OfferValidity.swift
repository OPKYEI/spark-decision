import Foundation

/// Per-field validation. Empty `missing` means the offer can be ranked normally;
/// otherwise the UI must show NEEDS REVIEW and refuse to compute per-mile / per-hour metrics.
struct OfferValidity: Equatable {
    let missing: [String]
    var isValid: Bool { missing.isEmpty }
}

extension OfferInput {
    func validity() -> OfferValidity {
        var missing: [String] = []
        if pay <= 0 { missing.append("pay") }
        if sparkMiles <= 0 { missing.append("miles") }
        if sparkMinutes <= 0 { missing.append("minutes") }
        if stops <= 0 { missing.append("stops") }
        return OfferValidity(missing: missing)
    }
}
