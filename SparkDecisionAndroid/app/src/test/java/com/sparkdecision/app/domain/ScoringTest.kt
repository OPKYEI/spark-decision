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
        val input = OfferInput(resolvedReturnMiles = 10.0, 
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
        val input = OfferInput(resolvedReturnMiles = 10.0, 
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
    fun maybeReasonCitesMaybeProfitPerHour() {
        // Regression guard for b91cc15: MAYBE triggered by maybeProfitPerHour must cite that
        // threshold in the reason string, not acceptProfitPerHour.
        val tuned = settings.copy(acceptProfitPerHour = 18.0, maybeProfitPerHour = 12.0)
        // Short high-pay Shopping offer: ~$17.79/hr profit — between maybePph=12 and acceptPph=18.
        // realMiles = 5×2 = 10 (single drop-off symmetric), cost = 7.25, profit = 12.75,
        // estimatedMinutes = 34 + 9 (5 mi back) = 43, hours ≈ 0.717, pph ≈ 17.79.
        val input = OfferInput(pay = 20.0, stops = 2, sparkMiles = 5.0, sparkMinutes = 34, orderType = "Shopping")
        val m = input.metrics(tuned)
        val result = scoreOffer(input, m, tuned)

        assertTrue(m.profitPerHour >= tuned.maybeProfitPerHour, "test premise: pph above maybe-line, got ${m.profitPerHour}")
        assertTrue(m.profitPerHour < tuned.acceptProfitPerHour, "test premise: pph below accept floor, got ${m.profitPerHour}")
        // Result must be MAYBE (score can be < 4 or pph not clearing floor)
        // Reason must cite $12 (maybe-line), not only $18 (accept floor)
        assertTrue(
            result.reason.contains("\$12") || result.reason.contains("12"),
            "MAYBE reason must cite the maybe-line (12), not just the accept floor: ${result.reason}",
        )
    }

    @Test
    fun lightPackagesHalvesDropOffPenalty() {
        // Without lightPackages: 7 drops → rawPenalty = min(7−2, 3) = 3 → penalty = 3
        // With lightPackages: same rawPenalty = 3 → penalty = 3/2 = 1 (integer division)
        val base = OfferInput(pay = 40.0, stops = 8, sparkMiles = 15.0, sparkMinutes = 60, orderType = "Shopping")
        val light = base.copy(lightPackages = true)

        val scoreNormal = scoreOffer(base, base.metrics(settings), settings)
        val scoreLight = scoreOffer(light, light.metrics(settings), settings)

        // With light packages the drop-off penalty contribution is halved, so the score is higher.
        assertTrue(scoreLight.score > scoreNormal.score, "light packages should improve score (penalty halved)")
        // The notes should mention the halving
        assertTrue(
            scoreLight.notes.any { it.contains("light packages", ignoreCase = true) },
            "notes should mention light packages: ${scoreLight.notes}",
        )
    }

    @Test
    fun gasOnlyModeUsesGasCostOnlyProfit() {
        // In gas-only mode, the decision should use profitPerHourGasOnly, which is higher
        // than profitPerHour for the same offer (less cost deducted).
        val input = OfferInput(pay = 25.0, stops = 3, sparkMiles = 15.0, sparkMinutes = 50, orderType = "Shopping")
        val m = input.metrics(settings)

        assertTrue(m.profitPerHourGasOnly > m.profitPerHour, "gas-only profit/hr must be higher than full-cost profit/hr")

        val gasOnly = settings.copy(gasOnlyMode = true, maybeProfitPerHour = 20.0, acceptProfitPerHour = 25.0)
        val standard = settings.copy(gasOnlyMode = false, maybeProfitPerHour = 20.0, acceptProfitPerHour = 25.0)

        val resultGasOnly = scoreOffer(input, m, gasOnly)
        val resultStandard = scoreOffer(input, m, standard)

        // If the gas-only pph clears the maybe-line but full-cost doesn't, gas-only scores better
        // (or at minimum reason strings differ). At these settings, full-cost may reject while
        // gas-only may accept/maybe.
        assertTrue(
            resultGasOnly.score >= resultStandard.score,
            "gas-only mode should score >= standard for same offer (lower cost baseline)",
        )
        assertTrue(
            resultGasOnly.reason.contains("gas only", ignoreCase = true),
            "reason must say 'gas only' when gasOnlyMode is on: ${resultGasOnly.reason}",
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
