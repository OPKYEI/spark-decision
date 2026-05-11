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

    /** Hard bounds on a per-trip miles ratio — drops single-trip outliers (logging errors,
     *  detours, missing odometer-end values that produced absurd ratios). */
    private const val MIN_RATIO = 0.5
    private const val MAX_RATIO = 4.0

    fun from(trips: List<Trip>): Calibration {
        val milesSamples = trips.mapNotNull { t ->
            val actual = t.actualMiles ?: return@mapNotNull null
            if (t.shownMiles <= 0 || actual <= 0) return@mapNotNull null
            val ratio = actual / t.shownMiles
            // Drop outliers — one mis-logged trip with odometer fat-fingered shouldn't
            // skew the multiplier permanently.
            if (ratio < MIN_RATIO || ratio > MAX_RATIO) return@mapNotNull null
            ratio
        }
        val minutesSamples = trips.mapNotNull { t ->
            if (t.shownMinutes <= 0) return@mapNotNull null
            (t.actualMinutes - t.shownMinutes).coerceAtLeast(0)
        }

        val sample = minOf(milesSamples.size, minutesSamples.size)
        if (sample < Calibration.MIN_TRIPS) return Calibration.NONE

        // v3.2: removed the .coerceAtLeast(1.0) floor. If your data consistently shows
        // Spark over-estimates miles (multiplier < 1.0), trust it. Reality should win.
        val multiplier = milesSamples.average()
        val avgExtra = minutesSamples.average().coerceAtLeast(0.0).toInt()
        return Calibration(
            milesMultiplier = multiplier,
            extraMinutes = avgExtra,
            sampleSize = sample,
        )
    }
}
