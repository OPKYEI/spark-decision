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
    // gasOnlyMode: score on gas-cost-only profit so a paid-off vehicle isn't penalised by
    // the full IRS-rate reserve. Labels say "profit (gas only)" throughout.
    val gasOnly = settings.gasOnlyMode
    val profitLabel = if (gasOnly) "profit (gas only)" else "profit"
    val pph = if (gasOnly) metrics.profitPerHourGasOnly else metrics.profitPerHour
    val profit = if (gasOnly) metrics.cashAfterGas else metrics.conservativeProfit
    val profitCostLabel = if (gasOnly) "after gas" else "after car costs"
    when {
        pph >= 30 -> { score += 4; notes += "\$%.0f/hr $profitLabel — strong, well above your \$%.0f/hr floor (+4).".format(pph, settings.acceptProfitPerHour) }
        pph >= settings.acceptProfitPerHour -> { score += 3; notes += "\$%.0f/hr $profitLabel — clears your \$%.0f/hr floor (+3).".format(pph, settings.acceptProfitPerHour) }
        pph >= settings.maybeProfitPerHour -> { score += 1; notes += "\$%.0f/hr $profitLabel — between your \$%.0f maybe-line and \$%.0f floor (+1).".format(pph, settings.maybeProfitPerHour, settings.acceptProfitPerHour) }
        pph < 6 -> { score -= 3; notes += "\$%.0f/hr $profitLabel — far below your \$%.0f/hr floor (−3).".format(pph, settings.acceptProfitPerHour) }
        else -> { score -= 1; notes += "\$%.0f/hr $profitLabel — below your \$%.0f/hr floor (−1).".format(pph, settings.acceptProfitPerHour) }
    }

    // ── Absolute profit floor ─────────────────────────────────────────────────────────────
    when {
        profit >= 20 -> { score += 2; notes += "\$%.0f $profitLabel $profitCostLabel (+2).".format(profit) }
        profit >= settings.minAbsoluteProfitAccept -> { score += 1; notes += "\$%.0f $profitLabel $profitCostLabel — above your \$%.0f minimum (+1).".format(profit, settings.minAbsoluteProfitAccept) }
        profit < 0 -> { score -= 3; notes += "Loses money $profitCostLabel (−3)." }
    }

    // ── $/mile — informational adjustment only (no longer a gate) ─────────────────────────
    val ppm = metrics.payPerMile
    when {
        ppm < 0.60 -> { score -= 1; notes += "\$%.2f/mi — hard on the vehicle (−1).".format(ppm) }
        ppm >= 2.0 -> { score += 1; notes += "\$%.2f/mi — excellent per-mile rate (+1).".format(ppm) }
    }

    // ── Drop-off risk (capped — time cost already captured in estimatedMinutes) ───────────
    if (input.dropOffs > 2) {
        // lightPackages: single-bag handoffs are fast and low-risk — halve the penalty.
        val rawPenalty = minOf(input.dropOffs - 2, settings.maxStopPenalty)
        val penalty = if (input.lightPackages) rawPenalty / 2 else rawPenalty
        score -= penalty
        val capNote = if (rawPenalty == settings.maxStopPenalty) ", capped" else ""
        val lightNote = if (input.lightPackages) ", halved (light packages)" else ""
        notes += "${input.dropOffs} drop-offs (−$penalty risk$capNote$lightNote)."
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
    val gasOnlySecondary = if (gasOnly)
        " (full-cost: \$%.0f/hr)".format(metrics.profitPerHour)
    else ""
    val (decision, explanation) = when {
        score >= 4 && pph >= settings.acceptProfitPerHour && profit >= settings.minAbsoluteProfitAccept ->
            Decision.ACCEPT to "Strong offer: \$%.0f/hr $profitLabel (your floor: \$%.0f)$gasOnlySecondary, \$%.0f $profitCostLabel over ~%d min real.".format(
                pph, settings.acceptProfitPerHour, profit, metrics.estimatedMinutes)
        score >= 2 || pph >= settings.maybeProfitPerHour ->
            Decision.MAYBE to "Borderline: \$%.0f/hr $profitLabel (your maybe-line: \$%.0f, floor: \$%.0f)$gasOnlySecondary, \$%.0f $profitCostLabel — only take if pickup is quick.".format(
                pph, settings.maybeProfitPerHour, settings.acceptProfitPerHour, profit)
        else ->
            Decision.REJECT to "Reject: \$%.0f/hr $profitLabel vs your \$%.0f/hr floor$gasOnlySecondary. Decline actively.".format(
                pph, settings.acceptProfitPerHour)
    }

    val reason = buildReason(decision, pph, profit, metrics.estimatedMinutes, settings, profitLabel, profitCostLabel)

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
    profitLabel: String = "profit",
    profitCostLabel: String = "after car costs",
): String = when (decision) {
    Decision.ACCEPT ->
        "\$%.0f/hr $profitLabel (your floor: \$%.0f) · \$%.0f $profitCostLabel over ~%d min real.".format(
            pph, settings.acceptProfitPerHour, profit, estimatedMinutes)
    Decision.MAYBE -> when {
        pph >= settings.acceptProfitPerHour ->
            "\$%.0f/hr $profitLabel clears your \$%.0f/hr floor, but risk flags cap it at MAYBE — check the notes.".format(
                pph, settings.acceptProfitPerHour)
        pph >= settings.maybeProfitPerHour ->
            "\$%.0f/hr $profitLabel — between your \$%.0f maybe-line and \$%.0f floor. Bump candidate: decline and watch for a re-offer.".format(
                pph, settings.maybeProfitPerHour, settings.acceptProfitPerHour)
        else ->
            "\$%.0f/hr $profitLabel is under your \$%.0f maybe-line, but other points keep it a MAYBE — check the notes.".format(
                pph, settings.maybeProfitPerHour)
    }
    Decision.REJECT ->
        "\$%.0f/hr $profitLabel vs your \$%.0f/hr floor. Decline actively — don't let it time out.".format(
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
