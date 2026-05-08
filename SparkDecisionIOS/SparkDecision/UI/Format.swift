import Foundation

enum Fmt {
    static func money(_ x: Double) -> String { String(format: "$%.2f", x) }
    static func rate(_ x: Double) -> String { String(format: "$%.2f/hr", x) }
    static func miles(_ x: Double) -> String { String(format: "%.1f mi", x) }
    static func minutes(_ x: Int) -> String { "\(x) min" }
    static func stops(_ x: Int) -> String { x == 1 ? "1 stop" : "\(x) stops" }

    /// Use these in place of money/rate when the underlying input is missing.
    static func moneyOrDash(_ x: Double, valid: Bool) -> String { valid ? money(x) : "--" }
    static func rateOrDash(_ x: Double, valid: Bool) -> String { valid ? rate(x) : "--" }

    /// Settings-style number formatting. Trims trailing zeros so 0.7250000238418579 displays
    /// as 0.725, while 26.0 stays 26.0 and 4.75 stays 4.75.
    static func number(_ x: Double, maxFractionDigits: Int = 3) -> String {
        let rounded = String(format: "%.\(maxFractionDigits)f", x)
        var trimmed = rounded
        while trimmed.hasSuffix("0") { trimmed.removeLast() }
        if trimmed.hasSuffix(".") { trimmed.removeLast() }
        return trimmed.isEmpty || trimmed == "-" ? "0" : trimmed
    }
}
