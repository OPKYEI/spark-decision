import Foundation

/// Parses Vision OCR lines into one-or-more ParsedOffer cards.
///
/// Strategy: cluster lines into vertical bands using top-Y proximity, then scan each band
/// for the canonical field patterns Spark uses on its offer cards.
enum OfferTextParser {

    private static let pay = try! NSRegularExpression(pattern: #"\$\s*(\d{1,3}(?:[.,]\d{1,2})?)"#)
    private static let stops = try! NSRegularExpression(
        pattern: #"(\d+)\s*stops?"#,
        options: [.caseInsensitive]
    )
    private static let miles = try! NSRegularExpression(
        pattern: #"(\d+(?:\.\d+)?)\s*mi(?:les)?\b"#,
        options: [.caseInsensitive]
    )
    private static let minutes = try! NSRegularExpression(
        pattern: #"(\d+)\s*min(?:ute)?s?\b"#,
        options: [.caseInsensitive]
    )

    // Order-type tokens to look for, longest-first so "Express Shopping" matches before "Shopping".
    private static let orderTypes = [
        "Express Shopping", "Shopping", "Curbside", "Express", "Delivery"
    ]

    static func parseCards(lines: [OfferOCR.Line]) -> [ParsedOffer] {
        guard !lines.isEmpty else { return [] }

        let sorted = lines.sorted { $0.topY < $1.topY }

        // Vertical clustering: a new band starts when the gap between the previous bottom and
        // the next top is bigger than ~1.6× the median line height. Spark cards are visibly
        // separated by more whitespace than the line-height inside a card.
        let heights = sorted.map { $0.height }.sorted()
        let medianHeight = heights[heights.count / 2]
        let gapThreshold = max(medianHeight * 1.6, 0.015)

        var bands: [[OfferOCR.Line]] = []
        var current: [OfferOCR.Line] = []
        var lastBottom: Double? = nil
        for line in sorted {
            let gap = (lastBottom != nil) ? (line.topY - lastBottom!) : 0
            if !current.isEmpty && gap > gapThreshold {
                bands.append(current)
                current = []
            }
            current.append(line)
            lastBottom = line.bottomY
        }
        if !current.isEmpty { bands.append(current) }

        let cards = bands.compactMap { parseBand($0) }
        if !cards.isEmpty { return cards }

        // Fallback: maybe the screenshot only contained one card, or banding misfired.
        if let single = parseBand(sorted) { return [single] }
        return []
    }

    private static func parseBand(_ band: [OfferOCR.Line]) -> ParsedOffer? {
        let raw = band.map(\.text).joined(separator: "\n")
        let payValue = firstMatch(pay, in: raw, group: 1)?
            .replacingOccurrences(of: ",", with: ".")
            .let { Double($0) }
        let stopsValue = firstMatch(stops, in: raw, group: 1).flatMap { Int($0) }
        let milesValue = firstMatch(miles, in: raw, group: 1).flatMap { Double($0) }
        let minutesValue = firstMatch(minutes, in: raw, group: 1).flatMap { Int($0) }
        let orderType = orderTypes.first { raw.range(of: $0, options: .caseInsensitive) != nil }

        // Only treat this band as a card if at least one Spark-specific signal is present —
        // otherwise it might be the screen header or a system notification.
        let hasSignal = payValue != nil || milesValue != nil || minutesValue != nil || stopsValue != nil
        if !hasSignal { return nil }

        return ParsedOffer(
            pay: payValue,
            stops: stopsValue,
            miles: milesValue,
            minutes: minutesValue,
            orderType: orderType,
            rawText: raw
        )
    }

    private static func firstMatch(_ regex: NSRegularExpression, in text: String, group: Int) -> String? {
        let nsText = text as NSString
        let range = NSRange(location: 0, length: nsText.length)
        guard let match = regex.firstMatch(in: text, options: [], range: range), match.numberOfRanges > group else {
            return nil
        }
        let r = match.range(at: group)
        if r.location == NSNotFound { return nil }
        return nsText.substring(with: r)
    }
}

private extension String {
    /// Tiny pipeline helper so the call sites above read top-to-bottom.
    func `let`<T>(_ transform: (String) -> T) -> T { transform(self) }
}
