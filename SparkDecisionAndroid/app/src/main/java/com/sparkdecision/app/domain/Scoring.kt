package com.sparkdecision.app.domain

data class ScoreResult(
    val score: Int,
    val decision: Decision,
    val reason: String,
    val explanation: String,
    val notes: List<String>,
)

/**
 * v4 unified scoring — profit per REAL hour is the master metric.
 *
 * Bugs fixed vs v3:
 *   1. Stop penalty was unbounded — a 24-stop offer took −21 from the penalty alone, making
 *      it impossible to accept regardless of pay. Now capped at [Settings.maxStopPenalty].
 *   2. $/hr was computed from sparkMinutes (card time), which was fiction for batch routes
 *      (a 21-stop run showing 17 min produced $305/hr). Now uses estimatedMinutes which
 *      includes the return leg and a plausibility floor for unknown-type routes.
 *   3. $/mile was a hard ACCEPT gate (>= 1.0 required). Per-mile is already inside
 *      vehicle cost via conservativeProfit — gating again double-counts. Removed as a gate;
 *      kept as a small informational adjustment (< $0.60 → −1, >= $2.00 → +1).
 *   4. scoreSingle and scoreBatch diverged in v3. Now there is one function. The thin
 *      aliases below keep existing call sites compiling.
 */
fun scoreOffer(input: OfferInput, metrics: OfferMetrics, settings: Settings = Settings.DEFAULT): ScoreResult {
    val validity = input.validity()
    if (!validity.isValid) return needsReviewResult(validity)

    var score = 0
    val notes = mutableListOf<String>()

    // ── Profit per real hour (master metric) ──────────────────────────────────────────────
    val pph = metrics.profitPerHour
    when {
        pph >= 30 -> { score += 4; notes += "\$%.0f/hr profit — strong, well above your \$%.0f/hr floor (+4).".format(pph, settings.acceptProfitPerHour) }
        pph >= settings.acceptProfitPerHour -> { score += 3; notes += "\$%.0f/hr profit — clears your \$%.0f/hr floor (+3).".format(pph, settings.acceptProfitPerHour) }
        pph >= settings.maybeProfitPerHour -> { score += 1; notes += "\$%.0f/hr profit — between your \$%.0f maybe-line and \$%.0f floor (+1).".format(pph, settings.maybeProfitPerHour, settings.acceptProfitPerHour) }
        pph < 6 -> { score -= 3; notes += "\$%.0f/hr profit — far below your \$%.0f/hr floor (−3).".format(pph, settings.acceptProfitPerHour) }
        else -> { score -= 1; notes += "\$%.0f/hr profit — below your \$%.0f/hr floor (−1).".format(pph, settings.acceptProfitPerHour) }
    }

    // ── Absolute profit floor ─────────────────────────────────────────────────────────────
    val profit = metrics.conservativeProfit
    when {
        profit >= 20 -> { score += 2; notes += "\$%.0f profit after car costs (+2).".format(profit) }
        profit >= settings.minAbsoluteProfitAccept -> { score += 1; notes += "\$%.0f profit after car costs — above your \$%.0f minimum (+1).".format(profit, settings.minAbsoluteProfitAccept) }
        profit < 0 -> { score -= 3; notes += "Loses money after car costs (−3)." }
    }

    // ── $/mile — informational adjustment only (no longer a gate) ─────────────────────────
    val ppm = metrics.payPerMile
    when {
        ppm < 0.60 -> { score -= 1; notes += "\$%.2f/mi — hard on the vehicle (−1).".format(ppm) }
        ppm >= 2.0 -> { score += 1; notes += "\$%.2f/mi — excellent per-mile rate (+1).".format(ppm) }
    }

    // ── Drop-off risk (capped — time cost already captured in estimatedMinutes) ───────────
    if (input.dropOffs > 2) {
        val penalty = minOf(input.dropOffs - 2, settings.maxStopPenalty)
        score -= penalty
        val capNote = if (penalty == settings.maxStopPenalty) ", capped" else ""
        notes += "${input.dropOffs} drop-offs (−$penalty risk$capNote)."
    }

    // ── Order-type risk ───────────────────────────────────────────────────────────────────
    if (input.shopping) { score -= 1; notes += "Shopping order — substitution/availability risk (−1)." }
    if (input.apartment) { score -= 1; notes += "Apartment drop-off (−1)." }

    // ── Session lock: ties up the car for a long stretch without great pay ────────────────
    if (metrics.estimatedMinutes > 90 && pph < 25) {
        score -= 2
        notes += "Long session ~${metrics.estimatedMinutes} min without premium rate (−2)."
    }

    // ── Decision ──────────────────────────────────────────────────────────────────────────
    val (decision, explanation) = when {
        score >= 4 && pph >= settings.acceptProfitPerHour && profit >= settings.minAbsoluteProfitAccept ->
            Decision.ACCEPT to "Strong offer: \$%.0f/hr profit (your floor: \$%.0f), \$%.0f after car costs over ~%d min real.".format(
                pph, settings.acceptProfitPerHour, profit, metrics.estimatedMinutes)
        score >= 2 || pph >= settings.maybeProfitPerHour ->
            Decision.MAYBE to "Borderline: \$%.0f/hr profit (your maybe-line: \$%.0f, floor: \$%.0f), \$%.0f after car costs — only take if pickup is quick.".format(
                pph, settings.maybeProfitPerHour, settings.acceptProfitPerHour, profit)
        else ->
            Decision.REJECT to "Reject: \$%.0f/hr profit vs your \$%.0f/hr floor. Decline actively.".format(
                pph, settings.acceptProfitPerHour)
    }

    val reason = buildReason(decision, pph, profit, metrics.estimatedMinutes, settings)

    return ScoreResult(
        score = score,
        decision = decision,
        reason = reason,
        explanation = explanation,
        notes = notes,
    )
}

/** Thin alias so existing Single-mode call sites compile unchanged. */
fun scoreSingle(input: OfferInput, metrics: OfferMetrics, settings: Settings = Settings.DEFAULT): ScoreResult =
    scoreOffer(input, metrics, settings)

/** Thin alias so existing Batch-mode call sites compile unchanged. */
fun scoreBatch(input: OfferInput, metrics: OfferMetrics, settings: Settings = Settings.DEFAULT): ScoreResult =
    scoreOffer(input, metrics, settings)

/**
 * v4.1 copy standard: every dollar figure is labeled, and every threshold comparison names
 * both numbers — the offer's and the user's tunable setting. Never a bare "$X/hr".
 */
private fun buildReason(
    decision: Decision,
    pph: Double,
    profit: Double,
    estimatedMinutes: Int,
    settings: Settings,
): String = when (decision) {
    Decision.ACCEPT ->
        "\$%.0f/hr profit (your floor: \$%.0f) · \$%.0f total over ~%d min real.".format(
            pph, settings.acceptProfitPerHour, profit, estimatedMinutes)
    Decision.MAYBE -> when {
        pph >= settings.acceptProfitPerHour ->
            "\$%.0f/hr profit clears your \$%.0f/hr floor, but risk flags cap it at MAYBE — check the notes.".format(
                pph, settings.acceptProfitPerHour)
        pph >= settings.maybeProfitPerHour ->
            "\$%.0f/hr profit — between your \$%.0f maybe-line and \$%.0f floor. Bump candidate: decline and watch for a re-offer.".format(
                pph, settings.maybeProfitPerHour, settings.acceptProfitPerHour)
        else ->
            "\$%.0f/hr profit is under your \$%.0f maybe-line, but other points keep it a MAYBE — check the notes.".format(
                pph, settings.maybeProfitPerHour)
    }
    Decision.REJECT ->
        "\$%.0f/hr profit vs your \$%.0f/hr floor. Decline actively — don't let it time out.".format(
            pph, settings.acceptProfitPerHour)
    Decision.NEEDS_REVIEW -> "Needs review: fix missing fields."
}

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
