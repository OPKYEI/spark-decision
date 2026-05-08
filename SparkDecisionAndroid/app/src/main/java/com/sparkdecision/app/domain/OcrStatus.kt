package com.sparkdecision.app.domain

/**
 * OCR trust tier surfaced on every batch card. Distinct from [Decision] — an offer can score
 * ACCEPT and still earn CHECK_OCR if the parsed numbers look implausible.
 *
 * - OK            : nothing suspicious.
 * - CHECK_OCR     : parsable but values smell wrong (e.g. $/hour > $100, $20+ pay with <2 mi).
 *                   Still ranked normally — we just flag a chip so the driver double-checks.
 * - NEEDS_REVIEW  : missing required fields. Excluded from ranking; only "Fix OCR" CTA shown.
 *                   Equivalent to [OfferValidity.isValid] == false.
 */
enum class OcrStatus { OK, CHECK_OCR, NEEDS_REVIEW }

/**
 * Compute OCR trust for an offer. Validity must be checked first — if missing fields exist
 * we always return NEEDS_REVIEW regardless of the suspicion heuristics.
 */
fun OfferInput.ocrStatus(): OcrStatus {
    val v = validity()
    if (!v.isValid) return OcrStatus.NEEDS_REVIEW

    // Suspicion heuristics — tuned for Spark offer cards. All must be valid (not just non-zero)
    // before we evaluate, so e.g. $20 pay with 0 miles can't trigger this since validity already
    // returned NEEDS_REVIEW above.
    val realMiles = if (roundTrip) sparkMiles * 2.0 else sparkMiles
    val totalMin = (sparkMinutes + extraMinutes).coerceAtLeast(1)
    val pph = pay / (totalMin / 60.0)

    if (pph > 100.0) return OcrStatus.CHECK_OCR
    // $20+ pay with very short route — almost certainly an OCR misread.
    if (pay >= 20.0 && realMiles < 2.0) return OcrStatus.CHECK_OCR
    // 1-3 minute drive on real money — probably OCR dropped a digit.
    if (sparkMinutes in 1..3 && pay >= 15.0) return OcrStatus.CHECK_OCR
    // Pay-per-mile above $5 is rare; usually means miles came out wrong.
    if (realMiles > 0 && pay / realMiles > 5.0 && pay >= 15.0) return OcrStatus.CHECK_OCR

    return OcrStatus.OK
}
