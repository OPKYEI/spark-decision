package com.sparkdecision.app.domain.live

import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.ocr.ParsedOffer
import kotlin.math.roundToInt

/**
 * One offer that has been parsed off the Spark accessibility tree, scored, and signed.
 * Same shape whether the screen has one offer or many.
 *
 * The [signature] is a strong key: the SAME offer card with parser drift produces the SAME
 * signature, but a genuinely different offer (different pay, miles, minutes, stops, type)
 * produces a DIFFERENT one.
 */
data class RankedLiveOffer(
    val offer: ParsedOffer,
    val metrics: OfferMetrics,
    val score: ScoreResult,
) {
    val signature: String get() = signatureOf(offer)

    companion object {
        /**
         * Validity gate. Mirrors the parser's contract exactly:
         *   pay > 0  AND  (miles > 0 OR minutes > 0)
         *
         * v4.5 used a stricter "all three positive" gate which silently dropped any offer
         * where Spark's accessibility tree presented pay+miles in one frame and minutes in a
         * later frame. That regression is what made v4.5 stop posting verdicts entirely.
         * Trust the parser.
         */
        fun isValid(offer: ParsedOffer): Boolean {
            val pay = offer.pay ?: return false
            if (pay <= 0.0) return false
            val miles = offer.miles ?: 0.0
            val minutes = offer.minutes ?: 0
            return miles > 0.0 || minutes > 0
        }

        fun signatureOf(offer: ParsedOffer): String {
            val payCents = ((offer.pay ?: 0.0) * 100).roundToInt()
            val milesTenths = ((offer.miles ?: 0.0) * 10).roundToInt()
            val minutes = offer.minutes ?: 0
            val stops = offer.stops ?: 1
            val type = (offer.orderType ?: "").trim().lowercase().ifBlank { "delivery" }
            return "$payCents|$milesTenths|$minutes|$stops|$type"
        }

        fun screenSignatureOf(ranked: List<RankedLiveOffer>): String =
            ranked.map { it.signature }.sorted().joinToString("/")
    }
}
