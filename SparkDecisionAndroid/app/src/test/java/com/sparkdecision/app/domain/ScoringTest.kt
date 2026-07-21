package com.sparkdecision.app.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * JVM unit tests for the unified v4 scorer. Runs under `./gradlew test`.
 */
class ScoringTest {

    private val settings = Settings.DEFAULT

    @Test
    fun real24StopOfferLandsMaybeNotMinus13() {
        // The real $79.97 / 47.9 mi / 24-stop capture that v3 scored −13 (unbounded stop
        // penalty). v4 must land it as a MAYBE at ~$12–13/hr profit.
        val input = OfferInput(
            pay = 79.97, stops = 24, sparkMiles = 47.9, sparkMinutes = 17,
            orderType = "",
        )
        val m = input.metrics(settings)
        val result = scoreOffer(input, m, settings)

        assertTrue(
            m.profitPerHour in 12.0..13.5,
            "expected ~\$12–13/hr profit, got ${m.profitPerHour}",
        )
        assertEquals(Decision.MAYBE, result.decision)
        assertTrue(result.score > -13, "score should not collapse under stop penalty, got ${result.score}")
    }

    @Test
    fun subDollarPerMileWithBigProfitCanAccept() {
        // v3 hard-rejected anything under $1/mile. With the gate removed, a sub-$1/mile
        // offer with a big absolute profit and strong profit/hr must be able to ACCEPT.
        val input = OfferInput(
            pay = 253.40, stops = 3, sparkMiles = 256.7, sparkMinutes = 126,
            orderType = "Curbside",
        )
        val m = input.metrics(settings)
        val result = scoreOffer(input, m, settings)

        assertTrue(m.payPerMile < 1.0, "test premise: sub-\$1/mile, got ${m.payPerMile}")
        assertTrue(m.conservativeProfit >= 60.0, "test premise: ~\$60 profit, got ${m.conservativeProfit}")
        assertEquals(Decision.ACCEPT, result.decision)
    }

    @Test
    fun stopPenaltyNeverExceedsMaxStopPenalty() {
        // Shopping type so drop-off count does not change the time model — the only
        // difference between 5 and 25 drop-offs is the (capped) risk penalty.
        val fiveDrops = OfferInput(
            pay = 40.0, stops = 6, sparkMiles = 15.0, sparkMinutes = 60, orderType = "Shopping",
        )
        val twentyFiveDrops = fiveDrops.copy(stops = 26)

        val scoreFive = scoreOffer(fiveDrops, fiveDrops.metrics(settings), settings)
        val scoreTwentyFive = scoreOffer(twentyFiveDrops, twentyFiveDrops.metrics(settings), settings)

        // 5 drops already hits the cap (5 − 2 = 3 = maxStopPenalty), so 25 drops must score
        // identically — the penalty cannot keep growing.
        assertEquals(scoreFive.score, scoreTwentyFive.score)
    }

    @Test
    fun aliasesForwardSettingsToScoreOffer() {
        // Regression for bug A: scoreSingle/scoreBatch silently dropped the settings
        // parameter, so user-tuned thresholds were ignored on the manual screens.
        val tuned = settings.copy(
            acceptProfitPerHour = 25.0,
            maybeProfitPerHour = 15.0,
            minAbsoluteProfitAccept = 12.0,
            maxStopPenalty = 2,
        )
        val input = OfferInput(
            pay = 35.0, stops = 8, sparkMiles = 18.0, sparkMinutes = 55, orderType = "Shopping",
        )
        val m = input.metrics(tuned)

        val direct = scoreOffer(input, m, tuned)
        assertEquals(direct, scoreSingle(input, m, tuned))
        assertEquals(direct, scoreBatch(input, m, tuned))

        // And the tuned thresholds must actually change the outcome vs defaults —
        // otherwise the forwarding assertion proves nothing.
        val withDefaults = scoreOffer(input, input.metrics(settings), settings)
        assertTrue(
            direct != withDefaults,
            "tuned settings should produce a different result than defaults for this offer",
        )
    }

    @Test
    fun reasonStringsInterpolateSuppliedThresholds() {
        val tuned = settings.copy(acceptProfitPerHour = 21.0, maybeProfitPerHour = 9.0)

        // A clear reject at these thresholds: low pay, long time.
        val reject = OfferInput(
            pay = 12.0, stops = 5, sparkMiles = 20.0, sparkMinutes = 70, orderType = "Shopping",
        )
        val rejectResult = scoreOffer(reject, reject.metrics(tuned), tuned)
        assertEquals(Decision.REJECT, rejectResult.decision)
        assertTrue(rejectResult.reason.contains("\$21"), "reason must cite the user's floor: ${rejectResult.reason}")
        assertTrue(rejectResult.reason.contains("profit"), "reason must label the rate as profit: ${rejectResult.reason}")

        // A clear accept: short shopping run with high pay.
        val accept = OfferInput(
            pay = 60.0, stops = 2, sparkMiles = 6.0, sparkMinutes = 30, orderType = "Shopping",
        )
        val acceptResult = scoreOffer(accept, accept.metrics(tuned), tuned)
        assertEquals(Decision.ACCEPT, acceptResult.decision)
        assertTrue(acceptResult.reason.contains("\$21"), "reason must cite the user's floor: ${acceptResult.reason}")
        assertTrue(acceptResult.reason.contains("profit"), "reason must label the rate as profit: ${acceptResult.reason}")
    }
}
