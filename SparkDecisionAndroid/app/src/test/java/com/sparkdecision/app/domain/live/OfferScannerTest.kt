package com.sparkdecision.app.domain.live

import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.Settings
import com.sparkdecision.app.domain.acceptAtPay
import com.sparkdecision.app.domain.metrics
import com.sparkdecision.app.domain.scoreOffer
import com.sparkdecision.app.ocr.ParsedOffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class OfferScannerTest {
    private fun t(s: String) = UiNode(text = s)
    private fun box(vararg c: UiNode) = UiNode(children = c.toList())
    private fun card(pay: String, route: String) = box(t(pay), t(route), t("Shopping"), t("ACCEPT"))
    private fun offer(pay: Double, miles: Double? = 10.0) = ParsedOffer(pay, 3, miles, 30, "Shopping", "")

    @Test fun readsEveryCardWithItsOwnNumbers() {
        val screen = box(t("Acceptance rate 62%"), t("Today \$84.10"),
            card("\$14.20", "3 stops · 8.1 miles · 34 min"), card("\$31.00", "5 stops · 19 mi · 55 min"))
        val offers = OfferScanner.scan(screen)
        assertEquals(listOf(14.2, 31.0), offers.map { it.pay })
        assertEquals(listOf(8.1, 19.0), offers.map { it.miles })
    }

    @Test fun unreadableCardDoesNotBorrowFromNeighbour() {
        val screen = box(box(t("Offer"), t("ACCEPT")), card("\$31.00", "19 mi · 55 min"))
        assertEquals(listOf(31.0), OfferScanner.scan(screen).map { it.pay })
    }

    @Test fun buttonLabelledOnParentAndChildIsOneAnchor() {
        val button = UiNode(desc = "Accept offer", children = listOf(t("Accept")))
        val screen = box(t("\$22.00"), t("2 stops"), t("12 miles"), t("40 mins"), button)
        assertEquals(22.0, OfferScanner.scan(screen).single().pay)
    }

    @Test fun findsDestinationAndSkipsStoreLine() {
        val areas = listOf("Potsdam", "Colton", "South Colton")
        assertEquals("South Colton", OfferScanner.findArea("Walmart Potsdam\nSouth Colton, NY", areas))
        assertNull(OfferScanner.findArea("Pickup at Walmart Potsdam", areas))
    }

    @Test fun boardKeepsScrolledOffOffersUntilTheyExpire() {
        var now = 0L
        val board = OfferBoard({ now }, 60_000L)
        board.update(listOf(offer(10.0, 5.0), offer(20.0, 9.0)))
        now = 5_000
        assertEquals(3, board.update(listOf(offer(20.0, 9.0), offer(30.0, 12.0))).size)
        now = 120_000
        assertEquals(1, board.update(listOf(offer(30.0, 12.0))).size)
    }

    @Test fun boardReplacesRepricedRouteAndMergesPartialParse() {
        val board = OfferBoard({ 0L })
        board.update(listOf(offer(20.0)))
        assertEquals(listOf(24.0), board.update(listOf(offer(24.0))).map { it.pay })
        assertEquals(10.0, board.update(listOf(offer(24.0, miles = null))).single().miles)
    }

    @Test fun singleDropTimeIncludesTheSameReturnAsMiles() {
        val m = OfferInput(pay = 20.0, stops = 2, sparkMiles = 16.0, sparkMinutes = 30, orderType = "Shopping").metrics()
        assertEquals(32.0, m.realMiles)
        assertEquals(60, m.estimatedMinutes) // 30 on the card + 16 mi back at 32 mph
    }

    @Test fun noRoundTripAddsNoReturnTime() {
        val m = OfferInput(pay = 20.0, stops = 4, sparkMiles = 10.0, sparkMinutes = 40, orderType = "Curbside", roundTrip = false).metrics()
        assertEquals(40, m.estimatedMinutes)
    }

    @Test fun acceptAtPayIsTheFirstPayThatAccepts() {
        val s = Settings.DEFAULT
        val input = OfferInput(pay = 8.0, stops = 3, sparkMiles = 12.0, sparkMinutes = 40, orderType = "Curbside")
        val target = acceptAtPay(input, s)!!
        fun decide(p: Double) = input.copy(pay = p).let { scoreOffer(it, it.metrics(s), s).decision }
        assertEquals(Decision.ACCEPT, decide(target))
        assertNotEquals(Decision.ACCEPT, decide(target - 0.5))
    }
}
