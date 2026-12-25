package com.sparkdecision.app.domain

import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.AreaCoords
import com.sparkdecision.app.data.ReturnDistance
import com.sparkdecision.app.data.ReturnDistanceResolver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * JVM unit tests for the v4 time/miles model in [OfferInput.metrics]. No Android types —
 * runs under `./gradlew test`.
 */
class OfferMetricsTest {

    private val settings = Settings.DEFAULT

    // Default settings: avgSpeedMph=32, the 10 mi multi-drop tests below use a 10 mi return.
    private val returnMinutes = (10.0 / settings.avgSpeedMph * 60).toInt()

    @Test
    fun shoppingAddsOnlyReturnTimeNoShopTimeDoubleCount() {
        // Spark's card time for Shopping already includes shop + delivery. Only the return
        // drive may be added on top.
        val input = OfferInput(resolvedReturnMiles = 10.0, 
            pay = 26.85, stops = 6, sparkMiles = 13.0, sparkMinutes = 50,
            orderType = "Shopping",
        )
        val m = input.metrics(settings)
        assertEquals(50 + returnMinutes, m.estimatedMinutes)
    }

    @Test
    fun curbsideAddsOnlyReturnTime() {
        val input = OfferInput(resolvedReturnMiles = 10.0, 
            pay = 20.0, stops = 4, sparkMiles = 10.0, sparkMinutes = 40,
            orderType = "Curbside",
        )
        val m = input.metrics(settings)
        assertEquals(40 + returnMinutes, m.estimatedMinutes)
    }

    @Test
    fun unknownTypePlausibilityFloorCorrectsAbsurdCardMinutes() {
        // Real capture: 56.7 mi / 21 stops / 17 min shown. The card's minutes are fiction —
        // the floor (drive time at avg speed + per-drop minutes + return leg) must land the
        // estimate in the 150–200 min range.
        val input = OfferInput(resolvedReturnMiles = 10.0, 
            pay = 79.97, stops = 21, sparkMiles = 56.7, sparkMinutes = 17,
            orderType = "",
        )
        val m = input.metrics(settings)
        assertTrue(
            m.estimatedMinutes in 150..200,
            "expected 150–200 real minutes, got ${m.estimatedMinutes}",
        )
    }

    @Test
    fun resolvedReturnMilesOverrideDefaultChain() {
        val base = OfferInput(pay = 30.0, stops = 5, sparkMiles = 20.0, sparkMinutes = 45, orderType = "Shopping")

        val withMeasured = base.copy(resolvedReturnMiles = 7.2, resolvedReturnSource = "measured").metrics(settings)
        assertEquals(7.2, withMeasured.returnMiles)
        assertEquals("measured", withMeasured.returnSource)

        val withGeocoded = base.copy(resolvedReturnMiles = 12.4, resolvedReturnSource = "geocoded").metrics(settings)
        assertEquals(12.4, withGeocoded.returnMiles)
        assertEquals("geocoded", withGeocoded.returnSource)

        val unresolved = base.metrics(settings)
        assertEquals(base.sparkMiles * settings.multiReturnShare, unresolved.returnMiles)
        assertEquals("default", unresolved.returnSource)
    }

    @Test
    fun resolutionOrderMeasuredBeatsGeocodedBeatsDefault() {
        val areas = mapOf(
            "canton" to AreaCoords.Area("Canton", 44.5959, -75.1693),
        )
        val measuredEntry = ReturnDistance(
            areaKey = "canton", displayName = "Canton", returnMiles = 6.5,
            source = "MEASURED", sampleCount = 3, updatedAt = 0L,
        )

        // Cache MEASURED wins over the geocodable asset entry.
        val measured = ReturnDistanceResolver.resolveFromLoaded("Canton", listOf(measuredEntry), areas, settings)
        assertEquals(6.5, measured?.miles)
        assertEquals("measured", measured?.source)

        // No cache → geocoded from the asset map (haversine × road factor), non-zero.
        val geocoded = ReturnDistanceResolver.resolveFromLoaded("Canton", emptyList(), areas, settings)
        assertEquals("geocoded", geocoded?.source)
        assertTrue(geocoded!!.miles > 0.0)

        // Unknown area → null → caller falls back to settings default.
        assertNull(ReturnDistanceResolver.resolveFromLoaded("Nowhereville", emptyList(), areas, settings))
        assertNull(ReturnDistanceResolver.resolveFromLoaded(null, emptyList(), areas, settings))
    }

    @Test
    fun singleDropOffSymmetricPathUsesCalibrationMultiplier() {
        val input = OfferInput(pay = 15.0, stops = 2, sparkMiles = 8.0, sparkMinutes = 25, orderType = "Shopping")

        val calibrated = Calibration(milesMultiplier = 1.8, extraMinutes = 0, sampleSize = 12)
        assertEquals(8.0 * 1.8, input.metrics(settings, calibrated).realMiles)

        // Without calibration data the symmetric path falls back to round-trip ×2.
        assertEquals(16.0, input.metrics(settings, Calibration.NONE).realMiles)
    }

    @Test
    fun lightPackagesHalvesMinPerDropForUnknownType() {
        // UNKNOWN type uses a plausibility floor: drive_time + drops * minPerDrop.
        // With lightPackages, minPerDrop is halved, so estimatedMinutes should be lower.
        val base = OfferInput(
            pay = 30.0, stops = 11, sparkMiles = 20.0, sparkMinutes = 17,
            orderType = "", // UNKNOWN
            lightPackages = false,
        )
        val light = base.copy(lightPackages = true)

        val mBase = base.metrics(settings)
        val mLight = light.metrics(settings)

        // Light packages → fewer per-drop minutes → plausibility floor lower → less estimated time
        assertTrue(
            mLight.estimatedMinutes < mBase.estimatedMinutes,
            "light packages should reduce estimatedMinutes for UNKNOWN type. base=${mBase.estimatedMinutes}, light=${mLight.estimatedMinutes}",
        )
    }

    @Test
    fun profitPerHourGasOnlyUsesGasCostOnly() {
        val input = OfferInput(
            pay = 30.0, stops = 3, sparkMiles = 12.0, sparkMinutes = 45,
            orderType = "Shopping",
        )
        val m = input.metrics(settings)

        // profitPerHourGasOnly = cashAfterGas / hours; use the metrics object's own gasCost
        // so we don't re-derive realMiles independently (which uses roundTrip, calibration, etc.)
        val hours = m.estimatedMinutes / 60.0
        val expected = m.cashAfterGas / hours
        assertEquals(expected, m.profitPerHourGasOnly, 0.01)
        // profitPerHourGasOnly > profitPerHour since gas cost < full vehicle cost
        assertTrue(m.profitPerHourGasOnly > m.profitPerHour)
    }

    @Test
    fun endsNearHomeDefaultIsFalse() {
        // Regression guard: ActiveTrip.endsNearHome must default to false so existing trips
        // (deserialized from SharedPrefs without the key) are not silently changed.
        val trip = com.sparkdecision.app.data.ActiveTrip(
            pay = 20.0, shownMiles = 10.0, shownMinutes = 40, stops = 3,
            orderType = "Shopping", decisionScore = 3,
            startTimestamp = 0L, odometerStart = null,
        )
        assertEquals(false, trip.endsNearHome)
    }

    @Test
    fun scenarioSpreadOnlyWhenReturnSourceIsDefault() {
        val base = OfferInput(pay = 26.85, stops = 6, sparkMiles = 13.0, sparkMinutes = 50, orderType = "Shopping")

        val unresolved = base.metrics(settings)
        assertEquals("default", unresolved.returnSource)
        assertNotEquals(unresolved.profitPerHourBest, unresolved.profitPerHourWorst)
        assertTrue(unresolved.profitPerHourBest > unresolved.profitPerHourWorst)

        // A resolved return leg collapses the spread — best == worst == the single estimate.
        val resolved = base.copy(resolvedReturnMiles = 9.0, resolvedReturnSource = "measured").metrics(settings)
        assertEquals(resolved.profitPerHour, resolved.profitPerHourBest)
        assertEquals(resolved.profitPerHour, resolved.profitPerHourWorst)
    }
}
