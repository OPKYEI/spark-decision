package com.sparkdecision.app.data

import com.sparkdecision.app.domain.Calibration

/**
 * Derive learned calibration values from the trip log.
 *
 * v4 fixes:
 *   1. Censoring bug: per-sample clamp at ≥0 on extraMinutes was biasing the mean upward.
 *      Trips that ran faster than Spark's estimate contributed 0 instead of a negative value.
 *      Fix: keep raw signed deltas; apply coerceAtLeast(0) only to the AGGREGATE.
 *
 *   2. Mean is not robust: one mis-logged trip (fat-fingered odometer, etc.) permanently
 *      skews the result. Fix: switch to median for both metrics. One outlier can no longer
 *      move the needle.
 */
object CalibrationCalculator {

    /** Hard bounds on a per-trip miles ratio — drops obvious logging errors. */
    private const val MIN_RATIO = 0.5
    private const val MAX_RATIO = 4.0

    fun from(trips: List<Trip>): Calibration {
        val milesSamples = trips.mapNotNull { t ->
            val actual = t.actualMiles ?: return@mapNotNull null
            if (t.shownMiles <= 0 || actual <= 0) return@mapNotNull null
            val ratio = actual / t.shownMiles
            if (ratio < MIN_RATIO || ratio > MAX_RATIO) return@mapNotNull null
            ratio
        }
        // v4: do NOT clamp each sample — keep negatives so the median accurately reflects
        // trips that ran faster than Spark estimated.
        val minutesSamples = trips.mapNotNull { t ->
            if (t.shownMinutes <= 0) return@mapNotNull null
            (t.actualMinutes - t.shownMinutes).toDouble()
        }

        val sample = minOf(milesSamples.size, minutesSamples.size)
        // Return share needs far fewer trips than the other two figures, so it stands alone.
        val shares = trips.mapNotNull { t ->
            if (t.stops <= 2 || t.shownMiles <= 0) return@mapNotNull null
            val back = t.measuredReturnMiles ?: t.actualMiles?.let { it - t.shownMiles }
                ?: return@mapNotNull null
            (back / t.shownMiles).takeIf { back >= 0.5 && it <= 1.2 }
        }
        val share = if (shares.size >= Calibration.MIN_MULTI_TRIPS) shares.median() else null

        if (sample < Calibration.MIN_TRIPS) return Calibration.NONE.copy(multiReturnShare = share)

        val multiplier = milesSamples.median()
        val avgExtra = minutesSamples.median().coerceAtLeast(0.0).toInt()
        return Calibration(
            milesMultiplier = multiplier,
            extraMinutes = avgExtra,
            sampleSize = sample,
            multiReturnShare = share,
        )
    }

    private fun List<Double>.median(): Double {
        if (isEmpty()) return 0.0
        val sorted = sorted()
        return if (sorted.size % 2 == 0)
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        else
            sorted[sorted.size / 2]
    }
}
