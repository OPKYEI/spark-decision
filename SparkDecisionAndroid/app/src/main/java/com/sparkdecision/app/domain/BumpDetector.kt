package com.sparkdecision.app.domain

import kotlin.math.abs

/**
 * v4.1 Section E: bump/re-offer detector. Walmart progressively raises pay on unclaimed
 * routes; seeing the same route signature (miles/stops/type) at different prices is
 * negotiating information at decision time. Purely informational — never alters the score.
 */
object BumpDetector {

    /** "≈ same price" tolerance and the minimum bump worth calling out. */
    private const val EPSILON = 0.5

    /** Minimum historical-high premium over current pay to call a re-bump "likely". */
    private const val MATERIAL_GAP = 2.0

    /**
     * Builds the chip text for the current sighting given prior sightings' pay values
     * (this route, 7-day lookback, current sighting excluded). Null when there is no
     * history or nothing noteworthy.
     */
    fun chip(currentPay: Double, historyPays: List<Double>): String? {
        if (historyPays.isEmpty()) return null
        val low = historyPays.min()
        val high = historyPays.max()
        val n = historyPays.size
        return when {
            // Same price as the low, but it has gone materially higher before — hold out.
            abs(currentPay - low) <= EPSILON && high - currentPay >= MATERIAL_GAP ->
                "Reached \$%.2f before — likely to bump".format(high)
            currentPay > low + EPSILON -> {
                val base = "Bumped +\$%.0f from \$%.2f (seen %d×)".format(currentPay - low, low, n)
                if (currentPay >= high - EPSILON) "$base — highest seen for this route" else base
            }
            currentPay >= high - EPSILON -> "Highest seen for this route"
            else -> null
        }
    }
}
