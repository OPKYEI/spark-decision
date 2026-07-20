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
        pph >= 30 -> { score += 4; notes += "\$%.0f/hr real profit — strong.".format(pph) }
        pph >= settings.acceptProfitPerHour -> { score += 3; notes += "\$%.0f/hr real profit.".format(pph) }
        pph >= settings.maybeProfitPerHour -> { score += 1; notes += "\$%.0f/hr real profit — borderline.".format(pph) }
        pph < 6 -> { score -= 3; notes += "\$%.0f/hr real profit — well below minimum.".format(pph) }
        else -> { score -= 1; notes += "\$%.0f/hr real profit — below threshold.".format(pph) }
    }

    // ── Absolute profit floor ─────────────────────────────────────────────────────────────
    val profit = metrics.conservativeProfit
    when {
        profit >= 20 -> { score += 2; notes += "\$%.0f profit after vehicle cost.".format(profit) }
        profit >= settings.minAbsoluteProfitAccept -> { score += 1; notes += "\$%.0f profit after vehicle cost.".format(profit) }
        profit < 0 -> { score -= 3; notes += "Loses money after vehicle cost." }
    }

    // ── $/mile — informational adjustment only (no longer a gate) ─────────────────────────
    val ppm = metrics.payPerMile
    when {
        ppm < 0.60 -> { score -= 1; notes += "Below \$0.60/mile — hard on the vehicle." }
        ppm >= 2.0 -> { score += 1; notes += "Excellent \$%.2f/mile.".format(ppm) }
    }

    // ── Drop-off risk (capped — time cost already captured in estimatedMinutes) ───────────
    if (input.dropOffs > 2) {
        val penalty = minOf(input.dropOffs - 2, settings.maxStopPenalty)
        score -= penalty
        notes += "${input.dropOffs} drop-offs — ${penalty}pt risk penalty (capped at ${settings.maxStopPenalty})."
    }

    // ── Order-type risk ───────────────────────────────────────────────────────────────────
    if (input.shopping) { score -= 1; notes += "Shopping — substitution/availability risk." }
    if (input.apartment) { score -= 1; notes += "Apartment/stairs/confusing drop-off risk." }

    // ── Session lock: ties up the car for a long stretch without great pay ────────────────
    if (metrics.estimatedMinutes > 90 && pph < 25) {
        score -= 2
        notes += "Long session (~${metrics.estimatedMinutes} min total) without strong profit/hr."
    }

    // ── Decision ──────────────────────────────────────────────────────────────────────────
    val (decision, explanation) = when {
        score >= 4 && pph >= settings.acceptProfitPerHour && profit >= settings.minAbsoluteProfitAccept ->
            Decision.ACCEPT to "Strong offer: \$%.0f/hr real profit, \$%.0f after vehicle cost over ~%d min.".format(
                pph, profit, metrics.estimatedMinutes)
        score >= 2 || pph >= settings.maybeProfitPerHour ->
            Decision.MAYBE to "Borderline: \$%.0f/hr, \$%.0f profit — only take if pickup is quick.".format(pph, profit)
        else ->
            Decision.REJECT to "Reject: \$%.0f/hr real profit is below your threshold. Decline actively.".format(pph)
    }

    val reason = buildReason(decision, pph, profit, metrics.estimatedMinutes, metrics.returnSource)

    return ScoreResult(
        score = score,
        decision = decision,
        reason = reason,
        explanation = explanation,
        notes = notes,
    )
}

/** Thin alias so existing Single-mode call sites compile unchanged. */
fun scoreSingle(input: OfferInput, metrics: OfferMetrics): ScoreResult =
    scoreOffer(input, metrics)

/** Thin alias so existing Batch-mode call sites compile unchanged. */
fun scoreBatch(input: OfferInput, metrics: OfferMetrics): ScoreResult =
    scoreOffer(input, metrics)

private fun buildReason(
    decision: Decision,
    pph: Double,
    profit: Double,
    estimatedMinutes: Int,
    returnSource: String,
): String {
    val srcNote = if (returnSource == "default") " (return est.)" else ""
    return when (decision) {
        Decision.ACCEPT -> "\$%.0f/hr real profit$srcNote, \$%.0f total over ~%d min.".format(pph, profit, estimatedMinutes)
        Decision.MAYBE -> "Maybe: \$%.0f/hr$srcNote — accept if the pickup is quick.".format(pph)
        Decision.REJECT -> "Reject: \$%.0f/hr$srcNote below threshold. Decline — don't time out.".format(pph)
        Decision.NEEDS_REVIEW -> "Needs review: fix missing fields."
    }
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
