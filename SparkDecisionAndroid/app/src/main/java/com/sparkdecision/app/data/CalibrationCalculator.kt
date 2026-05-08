package com.sparkdecision.app.data

import com.sparkdecision.app.domain.Calibration

/**
 * Derive learned calibration values from the trip log.
 *
 * - milesMultiplier = mean(actualMiles / shownMiles) for trips where both are positive.
 *   Captures how much further you actually drove vs. what Spark showed (round-trip + detours).
 *
 * - extraMinutes = mean(actualMinutes - shownMinutes) for trips where shownMinutes > 0,
 *   coerced to ≥ 0 since "less time than Spark showed" is rare and we don't want to subtract
 *   minutes from new offers.
 *
 * Returns [Calibration.NONE] until at least 10 trips qualify; below that the sample is too
 * small to trust over a hard-coded default.
 */
object CalibrationCalculator {

    fun from(trips: List<Trip>): Calibration {
        val milesSamples = trips.mapNotNull { t ->
            val actual = t.actualMiles ?: return@mapNotNull null
            if (t.shownMiles <= 0 || actual <= 0) return@mapNotNull null
            actual / t.shownMiles
        }
        val minutesSamples = trips.mapNotNull { t ->
            if (t.shownMinutes <= 0) return@mapNotNull null
            (t.actualMinutes - t.shownMinutes).coerceAtLeast(0)
        }

        val sample = minOf(milesSamples.size, minutesSamples.size)
        if (sample < Calibration.MIN_TRIPS) return Calibration.NONE

        val multiplier = milesSamples.average().coerceAtLeast(1.0)
        val avgExtra = minutesSamples.average().coerceAtLeast(0.0).toInt()
        return Calibration(
            milesMultiplier = multiplier,
            extraMinutes = avgExtra,
            sampleSize = sample,
        )
    }
}
