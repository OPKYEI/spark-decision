import Foundation

struct ScoreResult: Equatable {
    let score: Int
    let decision: Decision
    /// One-line summary shown on every card so the user sees *why* without expanding notes.
    let reason: String
    let explanation: String
    let notes: [String]
}

/// Single-offer scoring — same rubric as the Android `scoreSingle`.
func scoreSingle(_ input: OfferInput, _ metrics: OfferMetrics) -> ScoreResult {
    let validity = input.validity()
    if !validity.isValid { return needsReviewResult(validity) }

    var score = 0
    var notes: [String] = []

    if input.pay < 8 {
        score -= 3
        notes.append("Very low total pay.")
    }

    let ppm = metrics.payPerMile
    switch ppm {
    case ..<1.0:
        score -= 3
        notes.append("Below $1.00 per real mile.")
    case ..<1.25:
        notes.append("Weak mileage pay. Only take if pickup is easy and you need the order.")
    case ..<1.5:
        score += 2
        notes.append("Acceptable mileage pay.")
    case ..<2.0:
        score += 3
        notes.append("Good mileage pay.")
    default:
        score += 4
        notes.append("Excellent mileage pay.")
    }

    let pph = metrics.payPerHour
    switch pph {
    case ..<18:
        score -= 3
        notes.append("Low hourly pay before expenses.")
    case ..<22:
        notes.append("Barely okay hourly pay.")
    case ..<30:
        score += 2
        notes.append("Good hourly pay before expenses.")
    default:
        score += 3
        notes.append("Excellent hourly pay before expenses.")
    }

    if input.stops > 2 { score -= 1; notes.append("More than 2 stops adds time/risk.") }
    if input.shopping { score -= 1; notes.append("Shopping orders can take longer than the displayed minutes.") }
    if input.apartment { score -= 1; notes.append("Apartment/stairs/confusing drop-off risk.") }
    if input.heavy { score -= 1; notes.append("Heavy or many items.") }
    if input.badWeather { score -= 1; notes.append("Bad weather/night/unsafe area risk.") }

    let decision: Decision
    let explanation: String
    if score >= 4 && ppm >= 1.25 && pph >= 20 {
        decision = .accept
        explanation = "This offer looks worth taking based on pay, miles, and time."
    } else if score >= 2 {
        decision = .maybe
        explanation = "Only take it if pickup is quick and the order is easy."
    } else {
        decision = .reject
        explanation = "This offer probably is not worth your time and vehicle cost."
    }

    return ScoreResult(
        score: score,
        decision: decision,
        reason: reasonFor(decision: decision, ppm: ppm, pph: pph, profit: metrics.conservativeProfit),
        explanation: explanation,
        notes: notes
    )
}

/// Batch scoring — v2 rubric (different tier breakpoints than single).
func scoreBatch(_ input: OfferInput, _ metrics: OfferMetrics) -> ScoreResult {
    let validity = input.validity()
    if !validity.isValid { return needsReviewResult(validity) }

    var score = 0
    var notes: [String] = []

    let ppm = metrics.payPerMile
    switch ppm {
    case 2.0...:
        score += 4
        notes.append("Excellent pay/mile (>= $2.00).")
    case 1.5...:
        score += 3
        notes.append("Good pay/mile (>= $1.50).")
    case 1.25...:
        score += 2
        notes.append("Acceptable pay/mile (>= $1.25).")
    case ..<1.0:
        score -= 3
        notes.append("Bad pay/mile (< $1.00).")
    default:
        notes.append("Borderline pay/mile.")
    }

    let pph = metrics.payPerHour
    switch pph {
    case 30...:
        score += 3
        notes.append("Excellent pay/hour (>= $30).")
    case 22...:
        score += 2
        notes.append("Good pay/hour (>= $22).")
    case ..<18:
        score -= 3
        notes.append("Bad pay/hour (< $18).")
    default:
        notes.append("Borderline pay/hour.")
    }

    let profit = metrics.conservativeProfit
    switch profit {
    case 10...:
        score += 2
        notes.append("Strong profit after vehicle cost (>= $10).")
    case 5...:
        score += 1
        notes.append("Decent profit after vehicle cost (>= $5).")
    case ..<0:
        score -= 2
        notes.append("Negative profit after vehicle cost.")
    default:
        break
    }

    if input.shopping { score -= 1; notes.append("Shopping order.") }
    if input.heavy { score -= 1; notes.append("Heavy items.") }
    if input.apartment { score -= 1; notes.append("Apartment / confusing drop-off.") }
    if input.badWeather { score -= 1; notes.append("Bad weather / night.") }
    if input.stops > 2 { score -= 1; notes.append("More than 2 stops.") }

    let decision: Decision
    let explanation: String
    if score >= 4 && ppm >= 1.25 && pph >= 20 {
        decision = .accept
        explanation = "Take it."
    } else if score >= 2 {
        decision = .maybe
        explanation = "Only if pickup is quick."
    } else {
        decision = .reject
        explanation = "Skip."
    }

    return ScoreResult(
        score: score,
        decision: decision,
        reason: reasonFor(decision: decision, ppm: ppm, pph: pph, profit: profit, pay: input.pay, realMiles: metrics.realMiles),
        explanation: explanation,
        notes: notes
    )
}

private func needsReviewResult(_ validity: OfferValidity) -> ScoreResult {
    let missing = validity.missing.joined(separator: ", ")
    return ScoreResult(
        score: Int.min,
        decision: .needsReview,
        reason: "Needs review: missing \(missing). Tap Edit to fix OCR.",
        explanation: "Missing \(missing).",
        notes: ["Missing fields: \(missing)"]
    )
}

private func reasonFor(
    decision: Decision,
    ppm: Double,
    pph: Double,
    profit: Double,
    pay: Double = 0,
    realMiles: Double = 0
) -> String {
    switch decision {
    case .accept:
        if ppm >= 2.0 && pph >= 30 { return "Strong offer: high $/mile and good hourly rate." }
        if ppm >= 1.5 { return "Solid $/mile with healthy profit after vehicle cost." }
        return "Good balance of $/mile, hourly rate, and profit."
    case .maybe:
        if pph >= 22 && ppm < 1.25 { return "Maybe: good hourly rate but lower $/mile." }
        if profit < 5 { return "Maybe: hourly is okay but profit is thin." }
        return "Maybe: only take if pickup is quick."
    case .reject:
        // Big pay but the round-trip eats it — call out the trap.
        if pay >= 20 && ppm < 1.25 && realMiles >= 15 {
            return "High pay, but poor $/mile after the return trip."
        }
        if realMiles >= 20 && profit < 5 {
            return "Reject: long route with low vehicle-adjusted profit."
        }
        if ppm < 1.0 { return "Reject: below $1.00 per real mile." }
        if profit < 0 { return "Reject: loses money after vehicle cost." }
        if pph < 18 { return "Reject: hourly rate too low." }
        return "Reject: weak across pay, miles, and time."
    case .needsReview:
        return "Needs review: fix OCR fields."
    }
}
