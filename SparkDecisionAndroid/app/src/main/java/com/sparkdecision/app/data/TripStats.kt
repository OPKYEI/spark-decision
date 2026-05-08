package com.sparkdecision.app.data

data class TripStats(
    val count: Int,
    val avgPayPerHour: Double,
    val avgPayPerMile: Double,
    val avgActualMiles: Double,
    val avgActualMinutes: Double,
    val avgConservativeProfit: Double,
) {
    companion object {
        val EMPTY = TripStats(0, 0.0, 0.0, 0.0, 0.0, 0.0)

        /**
         * Compute averages over the given trips. Conservative profit uses the user's *current*
         * vehicle-cost setting so the historical average always reflects today's assumptions —
         * change the setting, the screen updates immediately.
         */
        fun from(trips: List<Trip>, vehicleCostPerMile: Double): TripStats {
            if (trips.isEmpty()) return EMPTY
            val withMiles = trips.mapNotNull { t -> t.actualMiles?.let { t to it } }

            val avgPph = trips.map { it.payPerHour }.average()
            val avgPpm = if (withMiles.isNotEmpty())
                withMiles.map { (t, m) -> t.pay / m }.average() else 0.0
            val avgMiles = if (withMiles.isNotEmpty()) withMiles.map { it.second }.average() else 0.0
            val avgMins = trips.map { it.actualMinutes.toDouble() }.average()
            val avgProfit = if (withMiles.isNotEmpty())
                withMiles.map { (t, m) -> t.pay - m * vehicleCostPerMile }.average() else 0.0

            return TripStats(
                count = trips.size,
                avgPayPerHour = avgPph,
                avgPayPerMile = avgPpm,
                avgActualMiles = avgMiles,
                avgActualMinutes = avgMins,
                avgConservativeProfit = avgProfit,
            )
        }
    }
}
