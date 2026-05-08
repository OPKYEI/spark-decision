import Foundation

/// OCR trust tier surfaced on every batch card. Distinct from `Decision` — an offer can score
/// ACCEPT and still earn `.checkOcr` if the parsed numbers look implausible.
///
/// - ok           : nothing suspicious.
/// - checkOcr     : parsable but values smell wrong (e.g. $/hr > $100, $20+ pay with <2 mi).
///                  Still ranked normally — we just flag a chip so the driver double-checks.
/// - needsReview  : missing required fields. Excluded from ranking; only "Fix OCR" CTA shown.
///                  Equivalent to `OfferValidity.isValid == false`.
enum OcrStatus { case ok, checkOcr, needsReview }

extension OfferInput {
    /// Compute OCR trust for this offer. Validity is checked first — if missing fields exist
    /// we always return `.needsReview` regardless of suspicion heuristics.
    func ocrStatus() -> OcrStatus {
        if !validity().isValid { return .needsReview }

        let realMiles = roundTrip ? sparkMiles * 2.0 : sparkMiles
        let totalMin = max(sparkMinutes + extraMinutes, 1)
        let pph = pay / (Double(totalMin) / 60.0)

        if pph > 100.0 { return .checkOcr }
        // $20+ pay with very short route — almost certainly an OCR misread.
        if pay >= 20.0 && realMiles < 2.0 { return .checkOcr }
        // 1-3 minute drive on real money — OCR probably dropped a digit.
        if (1...3).contains(sparkMinutes) && pay >= 15.0 { return .checkOcr }
        // Pay-per-mile above $5 is rare; usually means miles came out wrong.
        if realMiles > 0 && pay / realMiles > 5.0 && pay >= 15.0 { return .checkOcr }

        return .ok
    }
}
