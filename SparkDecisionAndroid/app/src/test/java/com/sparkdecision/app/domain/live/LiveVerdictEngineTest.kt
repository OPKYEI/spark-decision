package com.sparkdecision.app.domain.live

import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.ocr.ParsedOffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * JVM unit tests for [LiveVerdictEngine]. No Android types touched — runs under
 * `./gradlew test` without an emulator.
 *
 * Each test exercises one of the rules described in the engine docs.
 */
class LiveVerdictEngineTest {

    private var now = 10_000L
    private val engine = LiveVerdictEngine(
        clockMs = { now },
        noOfferGraceMs = 1_000L,
    )

    @Test
    fun freshScreenPosts() {
        val cmd = engine.onVisibleOffers(listOf(rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)))
        val post = assertIs<LiveVerdictCommand.PostOrUpdate>(cmd)
        assertTrue(post.isFreshScreen, "first post should be flagged fresh so caller buzzes")
        assertTrue(post.captureThisScreen, "first post should also capture")
    }

    @Test
    fun sameScreenDoesNotRepost() {
        val offer = rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)
        engine.onVisibleOffers(listOf(offer))

        val cmd = engine.onVisibleOffers(listOf(offer))
        assertEquals(LiveVerdictCommand.Keep, cmd)
    }

    @Test
    fun parserDriftSamePayMilesMinutesIsOneScreen() {
        // Two offers with imperceptibly different doubles (5.6 vs 5.6000001) should round to
        // the same milesTenths and produce the same signature → no double-fire.
        val first = rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)
        val second = rankedAccept(pay = 17.0, miles = 5.6000001, minutes = 16)

        engine.onVisibleOffers(listOf(first))
        val cmd = engine.onVisibleOffers(listOf(second))
        assertEquals(LiveVerdictCommand.Keep, cmd)
    }

    @Test
    fun changedMinutesCreatesNewScreenSignature() {
        engine.onVisibleOffers(listOf(rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)))

        val cmd = engine.onVisibleOffers(listOf(rankedAccept(pay = 17.0, miles = 5.6, minutes = 22)))
        val post = assertIs<LiveVerdictCommand.PostOrUpdate>(cmd)
        assertFalse(post.isFreshScreen, "subsequent update should not re-buzz")
    }

    @Test
    fun missingMinutesStillRanks_v45RegressionGuard() {
        // The v4.5 silence regression: the parser legitimately returns offers with miles set
        // but minutes still null on a partial render. The engine must accept these (validity
        // = pay AND (miles OR minutes)) because the SCORER will run with whatever fields are
        // present. If you tighten this gate again, expect "no verdict at all" reports.
        val offer = ParsedOffer(
            pay = 17.0, stops = 2, miles = 5.6, minutes = null,
            orderType = "Shopping", rawText = "",
        )
        assertTrue(RankedLiveOffer.isValid(offer), "pay + miles is enough")
    }

    @Test
    fun missingMilesStillRanks() {
        val offer = ParsedOffer(
            pay = 17.0, stops = 2, miles = null, minutes = 16,
            orderType = "Shopping", rawText = "",
        )
        assertTrue(RankedLiveOffer.isValid(offer), "pay + minutes is enough")
    }

    @Test
    fun zeroPayNeverValid() {
        val offer = ParsedOffer(
            pay = 0.0, stops = 2, miles = 5.6, minutes = 16,
            orderType = "Shopping", rawText = "",
        )
        assertFalse(RankedLiveOffer.isValid(offer))
    }

    @Test
    fun emptyOffersWithinGraceKeeps() {
        engine.onVisibleOffers(listOf(rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)))

        now += 500L
        val cmd = engine.onVisibleOffers(emptyList())
        assertEquals(LiveVerdictCommand.Keep, cmd, "one empty parse during a re-render shouldn't tear down")
    }

    @Test
    fun emptyOffersAfterGraceCancels() {
        engine.onVisibleOffers(listOf(rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)))

        now += 1_500L
        val cmd = engine.onVisibleOffers(emptyList())
        assertIs<LiveVerdictCommand.Cancel>(cmd)
    }

    @Test
    fun acceptRejectClickCancels() {
        engine.onVisibleOffers(listOf(rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)))
        val cmd = engine.onUserAcceptedOrRejected()
        assertIs<LiveVerdictCommand.Cancel>(cmd)

        // After cancel, a fresh offer should once again post as fresh.
        val next = engine.onVisibleOffers(listOf(rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)))
        val post = assertIs<LiveVerdictCommand.PostOrUpdate>(next)
        assertTrue(post.isFreshScreen)
    }

    @Test
    fun systemUiNeverCancels() {
        engine.onVisibleOffers(listOf(rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)))
        assertEquals(LiveVerdictCommand.Keep, engine.onSystemUiOrNotificationShade())
    }

    @Test
    fun multiOfferSortedSignatureStableUnderReorder() {
        val a = rankedAccept(pay = 24.0, miles = 5.6, minutes = 16)
        val b = rankedAccept(pay = 31.66, miles = 16.8, minutes = 39)

        engine.onVisibleOffers(listOf(a, b))
        // Spark rendering can swap the order from one frame to the next — same screen, same sig.
        val cmd = engine.onVisibleOffers(listOf(b, a))
        assertEquals(LiveVerdictCommand.Keep, cmd)
    }

    @Test
    fun captureDedupeWithinWindow() {
        val offer = rankedAccept(pay = 17.0, miles = 5.6, minutes = 16)
        val first = engine.onVisibleOffers(listOf(offer))
        val firstPost = assertIs<LiveVerdictCommand.PostOrUpdate>(first)
        assertTrue(firstPost.captureThisScreen)

        // Cancel and re-show the same screen within the dedupe window — capture should NOT
        // re-fire because we already wrote rows for that signature.
        engine.onUserAcceptedOrRejected()
        now += 1_000L
        val second = engine.onVisibleOffers(listOf(offer))
        val secondPost = assertIs<LiveVerdictCommand.PostOrUpdate>(second)
        assertFalse(
            secondPost.captureThisScreen,
            "same screenSig within 90s should suppress capture even after re-post",
        )
    }

    // ---------- Test helpers ----------

    private fun rankedAccept(pay: Double, miles: Double, minutes: Int): RankedLiveOffer {
        val offer = ParsedOffer(
            pay = pay, stops = 2, miles = miles, minutes = minutes,
            orderType = "Shopping", rawText = "",
        )
        // v4.1: fills the v4 constructor params (return leg + profit/hr) that this
        // helper predates. Values mirror the pre-v4 assumptions: no vehicle cost, no
        // return leg, so profit/hr == gross pay/hr.
        val metrics = OfferMetrics(
            realMiles = miles * 2,
            returnMiles = 0.0,
            returnSource = "default",
            totalMinutes = minutes,
            estimatedMinutes = minutes,
            payPerMile = pay / (miles * 2),
            payPerHour = pay / (minutes / 60.0),
            gasCost = 0.0, gasProfit = pay,
            conservativeVehicleCost = 0.0, conservativeProfit = pay,
            cashAfterGas = pay,
            profitPerHour = pay / (minutes / 60.0),
            profitPerHourGasOnly = pay / (minutes / 60.0),
            gasReserve = 0.0, totalVehicleReserve = 0.0, carReserve = 0.0,
            hasFullRoute = true,
            profitPerHourBest = pay / (minutes / 60.0),
            profitPerHourWorst = pay / (minutes / 60.0),
        )
        val score = ScoreResult(
            score = 5,
            decision = Decision.ACCEPT,
            reason = "ok",
            explanation = "ok",
            notes = emptyList(),
        )
        return RankedLiveOffer(offer, metrics, score)
    }
}
