package com.sparkdecision.app.domain

data class ScoreResult(
    val score: Int,
    val decision: Decision,
    /** One-line summary shown on every card so the user sees *why* without expanding notes. */
    val reason: String,
    val explanation: String,
    val notes: List<String>,
)

/**
 * Scoring — v3.2 recalibration.
 *
 * Council findings (May 2026) pointed out two structural issues with the original tiers:
 *   1. `$/mile` thresholds were applied to round-trip miles but matched the conventions
 *      that driver communities quote for one-way Spark miles. Effective $/mi requirements
 *      were ~2× what drivers actually consider "good" — we were rejecting decent offers.
 *      All `$/mile` tiers slide down ~0.25 to align with one-way community benchmarks.
 *
 *   2. `scoreBatch` was missing the `pay < $8` penalty that `scoreSingle` had. A $5 / 1 mi /
 *      5 min trash offer scored as ACCEPT in batch and REVIEW in single. Fixed.
 *
 * Also dropped: `heavy` and `badWeather` inputs were dead weight — the accessibility
 * auto-capture path hardcoded them to false; only the manual-entry path ever set them,
 * which most users never used. Penalties for those removed.
 *
 * Added: linear stops compounding (3 stops = −1, 4 = −2, 5 = −3) and a long-trip
 * opportunity-cost penalty (−2 when the trip locks you in for > 45 min and $/hr < $30).
 */
fun scoreSingle(input: OfferInput, metrics: OfferMetrics): ScoreResult {
    val validity = input.validity()
    if (!validity.isValid) return needsReviewResult(validity)

    var score = 0
    val notes = mutableListOf<String>()

    if (input.pay < 8) {
        score -= 3; notes += "Very low total pay."
    }

    val ppm = metrics.payPerMile
    when {
        ppm < 0.75 -> { score -= 3; notes += "Below \$0.75 per real mile." }
        ppm < 1.0 -> notes += "Weak mileage pay. Only take if pickup is easy and you need the order."
        ppm < 1.25 -> { score += 2; notes += "Acceptable mileage pay." }
        ppm < 1.75 -> { score += 3; notes += "Good mileage pay." }
        else -> { score += 4; notes += "Excellent mileage pay." }
    }

    val pph = metrics.payPerHour
    when {
        pph < 18 -> { score -= 3; notes += "Low hourly pay before expenses." }
        pph < 22 -> notes += "Barely okay hourly pay."
        pph < 30 -> { score += 2; notes += "Good hourly pay before expenses." }
        else -> { score += 3; notes += "Excellent hourly pay before expenses." }
    }

    // v3.19: penalty triggers when drop-offs > 2, NOT raw stops > 2. Spark counts the
    // Walmart pickup as stop #1, so the old condition fired one stop too early.
    if (input.dropOffs > 2) {
        val extra = input.dropOffs - 2
        score -= extra
        notes += "$extra extra drop-off${if (extra == 1) "" else "s"} beyond 2 — adds time and risk."
    }
    if (input.shopping) { score -= 1; notes += "Shopping orders can take longer than the displayed minutes." }
    if (input.apartment) { score -= 1; notes += "Apartment/stairs/confusing drop-off risk." }

    if (metrics.totalMinutes > 45 && pph < 30) {
        score -= 2
        notes += "Long trip (${metrics.totalMinutes} min) without strong hourly pay — opportunity cost."
    }

    val (decision, explanation) = when {
        score >= 4 && ppm >= 1.0 && pph >= 20 ->
            Decision.ACCEPT to "This offer looks worth taking based on pay, miles, and time."
        score >= 2 ->
            Decision.MAYBE to "Only take it if pickup is quick and the order is easy."
        else ->
            Decision.REJECT to "This offer probably is not worth your time and vehicle cost."
    }
    return ScoreResult(
        score = score,
        decision = decision,
        reason = reasonForSingle(decision, ppm, pph, metrics.conservativeProfit),
        explanation = explanation,
        notes = notes,
    )
}

/**
 * Batch ranking score per the v2 rubric in the spec. Used to compare offers against each other.
 */
fun scoreBatch(input: OfferInput, metrics: OfferMetrics): ScoreResult {
    val validity = input.validity()
    if (!validity.isValid) return needsReviewResult(validity)

    var score = 0
    val notes = mutableListOf<String>()

    // Mirror of scoreSingle's absolute-pay floor — was missing before and let trash low-pay
    // batch offers score ACCEPT.
    if (input.pay < 8) {
        score -= 3; notes += "Very low total pay (< \$8)."
    }

    val ppm = metrics.payPerMile
    when {
        ppm >= 1.75 -> { score += 4; notes += "Excellent pay/mile (>= \$1.75)." }
        ppm >= 1.25 -> { score += 3; notes += "Good pay/mile (>= \$1.25)." }
        ppm >= 1.00 -> { score += 2; notes += "Acceptable pay/mile (>= \$1.00)." }
        ppm < 0.75 -> { score -= 3; notes += "Bad pay/mile (< \$0.75)." }
        else -> notes += "Borderline pay/mile."
    }

    val pph = metrics.payPerHour
    when {
        pph >= 30 -> { score += 3; notes += "Excellent pay/hour (>= \$30)." }
        pph >= 22 -> { score += 2; notes += "Good pay/hour (>= \$22)." }
        pph < 18 -> { score -= 3; notes += "Bad pay/hour (< \$18)." }
        else -> notes += "Borderline pay/hour."
    }

    val profit = metrics.conservativeProfit
    when {
        profit >= 8 -> { score += 2; notes += "Strong profit after vehicle cost (>= \$8)." }
        profit >= 3 -> { score += 1; notes += "Decent profit after vehicle cost (>= \$3)." }
        profit < 0 -> { score -= 2; notes += "Negative profit after vehicle cost." }
        else -> Unit
    }

    if (input.shopping) { score -= 1; notes += "Shopping order." }
    if (input.apartment) { score -= 1; notes += "Apartment / confusing drop-off." }
    // v3.19: drop-offs basis (see scoreSingle's matching block for rationale).
    if (input.dropOffs > 2) {
        val extra = input.dropOffs - 2
        score -= extra
        notes += "$extra extra drop-off${if (extra == 1) "" else "s"} beyond 2."
    }

    if (metrics.totalMinutes > 45 && pph < 30) {
        score -= 2
        notes += "Long trip (${metrics.totalMinutes} min), \$/hr under \$30 — opportunity cost."
    }

    val (decision, explanation) = when {
        score >= 4 && ppm >= 1.0 && pph >= 20 ->
            Decision.ACCEPT to "Take it."
        score >= 2 ->
            Decision.MAYBE to "Only if pickup is quick."
        else ->
            Decision.REJECT to "Skip."
    }
    return ScoreResult(
        score = score,
        decision = decision,
        reason = reasonForBatch(decision, ppm, pph, profit, input.pay, metrics.realMiles),
        explanation = explanation,
        notes = notes,
    )
}

/**
 * Score result used for invalid offers — they're still shown in the list, but ranked last and
 * never recommended. Score is set to a sentinel that puts them strictly below any valid result.
 */
private fun needsReviewResult(validity: OfferValidity): ScoreResult {
    val missing = validity.missing.joinToString(", ")
    return ScoreResult(
        score = Int.MIN_VALUE,
        decision = Decision.NEEDS_REVIEW,
        reason = "Needs review: missing $missing. Tap Edit to fix OCR.",
        explanation = "Missing $missing.",
        notes = listOf("Missing fields: $missing"),
    )
}

private fun reasonForBatch(
    decision: Decision,
    ppm: Double,
    pph: Double,
    profit: Double,
    pay: Double = 0.0,
    realMiles: Double = 0.0,
): String =
    when (decision) {
        Decision.ACCEPT -> when {
            ppm >= 1.75 && pph >= 30 -> "Strong offer: high \$/mile and good hourly rate."
            ppm >= 1.25 -> "Solid \$/mile with healthy profit after vehicle cost."
            else -> "Good balance of \$/mile, hourly rate, and profit."
        }
        Decision.MAYBE -> when {
            pph >= 22 && ppm < 1.0 -> "Maybe: good hourly rate but lower \$/mile."
            profit < 3 -> "Maybe: hourly is okay but profit is thin."
            else -> "Maybe: only take if pickup is quick."
        }
        Decision.REJECT -> when {
            pay >= 20 && ppm < 1.0 && realMiles >= 15 ->
                "High pay, but poor \$/mile after the return trip."
            realMiles >= 20 && profit < 3 ->
                "Reject: long route with low vehicle-adjusted profit."
            ppm < 0.75 -> "Reject: below \$0.75 per real mile."
            profit < 0 -> "Reject: loses money after vehicle cost."
            pph < 18 -> "Reject: hourly rate too low."
            else -> "Reject: weak across pay, miles, and time."
        }
        Decision.NEEDS_REVIEW -> "Needs review: fix OCR fields."
    }

private fun reasonForSingle(decision: Decision, ppm: Double, pph: Double, profit: Double): String =
    reasonForBatch(decision, ppm, pph, profit)
