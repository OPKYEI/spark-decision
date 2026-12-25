package com.sparkdecision.app.domain

import com.sparkdecision.app.data.CalibrationCalculator
import com.sparkdecision.app.data.Trip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReturnShareTest {
    private val offer = OfferInput(pay = 60.0, stops = 11, sparkMiles = 30.0, sparkMinutes = 75, orderType = "Curbside")

    private fun trip(back: Double) = Trip(
        pay = 40.0, shownMiles = 20.0, shownMinutes = 60, stops = 8, orderType = "Curbside",
        startTimestamp = 0, endTimestamp = 3_600_000, odometerStart = 100.0, odometerEnd = 120.0 + back,
        gasPricePerGallon = 3.5, decisionScore = 0, worthIt = true, notes = "",
    )

    @Test fun multiDropReturnScalesWithRoute() {
        val m = offer.metrics()
        assertEquals(22.5, m.returnMiles)
        assertEquals(117, m.estimatedMinutes)
    }

    @Test fun fiveLoggedTripsReplaceTheGuess() {
        val learned = CalibrationCalculator.from(List(5) { trip(12.0) })
        assertEquals(0.6, learned.multiReturnShare)
        assertEquals(18.0, offer.metrics(calibration = learned).returnMiles)
        assertNull(CalibrationCalculator.from(List(4) { trip(12.0) }).multiReturnShare)
    }
}
