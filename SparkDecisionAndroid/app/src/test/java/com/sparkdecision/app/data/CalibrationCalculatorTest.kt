package com.sparkdecision.app.data

import com.sparkdecision.app.domain.Calibration
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * JVM unit tests for [CalibrationCalculator] — the v4 median-based learner.
 * Runs under `./gradlew test`.
 */
class CalibrationCalculatorTest {

    /**
     * Builds a trip whose miles ratio (actual/shown) is [milesRatio] and whose minute
     * delta (actual − shown) is [minuteDelta]. Shown values are fixed so each parameter
     * maps 1:1 onto a calibration sample.
     */
    private fun trip(milesRatio: Double, minuteDelta: Int): Trip {
        val shownMiles = 10.0
        val shownMinutes = 30
        val actualMinutes = shownMinutes + minuteDelta
        return Trip(
            pay = 20.0,
            shownMiles = shownMiles,
            shownMinutes = shownMinutes,
            stops = 3,
            orderType = "Shopping",
            startTimestamp = 0L,
            endTimestamp = actualMinutes * 60_000L,
            odometerStart = 1000.0,
            odometerEnd = 1000.0 + shownMiles * milesRatio,
            gasPricePerGallon = 4.75,
            decisionScore = 0,
            worthIt = true,
            notes = "",
        )
    }

    @Test
    fun negativeMinuteDeltasPullTheMedianDown() {
        // Censoring regression: 8 of 11 trips ran FASTER than Spark's estimate. Under the
        // old per-sample clamp-at-0 + mean, the three +30 outliers would have produced a
        // positive extra-minutes value (~8). With signed deltas and a median, the aggregate
        // is negative and clamps to exactly 0.
        val trips = List(8) { trip(milesRatio = 1.5, minuteDelta = -10) } +
            List(3) { trip(milesRatio = 1.5, minuteDelta = 30) }

        val calibration = CalibrationCalculator.from(trips)
        assertEquals(0, calibration.extraMinutes)
        assertEquals(11, calibration.sampleSize)
    }

    @Test
    fun fewNegativeOutliersDoNotDragPositiveMedian() {
        val trips = List(9) { trip(milesRatio = 1.5, minuteDelta = 6) } +
            List(2) { trip(milesRatio = 1.5, minuteDelta = -20) }

        assertEquals(6, CalibrationCalculator.from(trips).extraMinutes)
    }

    @Test
    fun singleOutlierDoesNotMoveTheMedian() {
        // Ten clean trips at ratio 1.5 plus one fat-fingered odometer at 3.9 (inside the
        // 0.5–4.0 sanity bounds, so only the median protects us). The multiplier must not
        // budge.
        val trips = List(10) { trip(milesRatio = 1.5, minuteDelta = 5) } +
            trip(milesRatio = 3.9, minuteDelta = 5)

        assertEquals(1.5, CalibrationCalculator.from(trips).milesMultiplier)
    }

    @Test
    fun medianHandlesOddCounts() {
        // 11 distinct ratios 1.0..2.0 — the median is the middle value, 1.5.
        val trips = (0..10).map { trip(milesRatio = 1.0 + it * 0.1, minuteDelta = 5) }
        assertEquals(1.5, CalibrationCalculator.from(trips).milesMultiplier, absoluteTolerance = 1e-9)
    }

    @Test
    fun medianHandlesEvenCounts() {
        // 10 distinct ratios 1.0..1.9 — the median averages the middle two (1.4, 1.5).
        val trips = (0..9).map { trip(milesRatio = 1.0 + it * 0.1, minuteDelta = 5) }
        assertEquals(1.45, CalibrationCalculator.from(trips).milesMultiplier, absoluteTolerance = 1e-9)
    }

    @Test
    fun belowMinTripsReturnsNone() {
        val trips = List(Calibration.MIN_TRIPS - 1) { trip(milesRatio = 1.5, minuteDelta = 5) }
        assertEquals(false, CalibrationCalculator.from(trips).hasData) // the return share alone may be learned
    }
}
