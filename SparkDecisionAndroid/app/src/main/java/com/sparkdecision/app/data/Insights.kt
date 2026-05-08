package com.sparkdecision.app.data

import com.sparkdecision.app.domain.Settings

/**
 * Derived stats unlocked once the trip log has at least 10 entries. Below that threshold the
 * UI shows a "log 10 trips to unlock" prompt instead — small samples are misleading.
 */
data class Insights(
    val tripCount: Int,
    val averageMilesMultiplier: Double,
    val averageExtraMinutes: Double,
    val averageProfitAfterVehicleCost: Double,
    val averageSafeToSpendPerHour: Double,
    val bestOrderType: OrderTypeRanking?,
    val worstOrderType: OrderTypeRanking?,
)

data class OrderTypeRanking(
    val orderType: String,
    val tripCount: Int,
    val avgPayPerHour: Double,
    val avgSafeToSpendPerHour: Double,
)

object InsightsCalculator {

    private const val MIN_TRIPS = 10
    private const val MIN_TRIPS_PER_TYPE = 3

    /** Returns null when there aren't enough trips to surface trustworthy insights. */
    fun from(trips: List<Trip>, settings: Settings): Insights? {
        if (trips.size < MIN_TRIPS) return null

        val milesSamples = trips.mapNotNull { t ->
            val actual = t.actualMiles ?: return@mapNotNull null
            if (t.shownMiles <= 0 || actual <= 0) return@mapNotNull null
            actual / t.shownMiles
        }
        val minutesSamples = trips.mapNotNull { t ->
            if (t.shownMinutes <= 0) return@mapNotNull null
            (t.actualMinutes - t.shownMinutes).coerceAtLeast(0).toDouble()
        }
        val profitSamples = trips.mapNotNull { t ->
            val actual = t.actualMiles ?: return@mapNotNull null
            t.pay - actual * settings.vehicleCostPerMile
        }
        val safeToSpendPerHourSamples = trips.mapNotNull { t ->
            val actual = t.actualMiles ?: return@mapNotNull null
            val mins = t.actualMinutes
            if (mins <= 0) return@mapNotNull null
            val profit = t.pay - actual * settings.vehicleCostPerMile
            val safeToSpend = if (settings.taxReserveEnabled)
                profit - profit.coerceAtLeast(0.0) * settings.taxReservePercent
            else profit
            safeToSpend / (mins / 60.0)
        }

        // Per-order-type ranking — only types with ≥ 3 trips are eligible to win or lose.
        val perTypeAvg = trips
            .groupBy { it.orderType.ifBlank { "Delivery" } }
            .filter { it.value.size >= MIN_TRIPS_PER_TYPE }
            .mapValues { (_, group) ->
                val pphSamples = group.filter { it.actualMinutes > 0 }.map { it.payPerHour }
                val s2sSamples = group.mapNotNull { t ->
                    val mins = t.actualMinutes
                    if (mins <= 0) return@mapNotNull null
                    val actual = t.actualMiles ?: return@mapNotNull null
                    val profit = t.pay - actual * settings.vehicleCostPerMile
                    val safe = if (settings.taxReserveEnabled)
                        profit - profit.coerceAtLeast(0.0) * settings.taxReservePercent
                    else profit
                    safe / (mins / 60.0)
                }
                Triple(group.size, pphSamples.averageOrZero(), s2sSamples.averageOrZero())
            }

        val bestType = perTypeAvg.maxByOrNull { it.value.third }?.let { (k, v) ->
            OrderTypeRanking(orderType = k, tripCount = v.first, avgPayPerHour = v.second, avgSafeToSpendPerHour = v.third)
        }
        val worstType = perTypeAvg.minByOrNull { it.value.third }?.let { (k, v) ->
            OrderTypeRanking(orderType = k, tripCount = v.first, avgPayPerHour = v.second, avgSafeToSpendPerHour = v.third)
        }
        // Don't surface "best == worst" when only one type has enough samples.
        val (best, worst) = if (bestType != null && worstType != null && bestType.orderType == worstType.orderType)
            (bestType to null) else (bestType to worstType)

        return Insights(
            tripCount = trips.size,
            averageMilesMultiplier = milesSamples.averageOrZero(),
            averageExtraMinutes = minutesSamples.averageOrZero(),
            averageProfitAfterVehicleCost = profitSamples.averageOrZero(),
            averageSafeToSpendPerHour = safeToSpendPerHourSamples.averageOrZero(),
            bestOrderType = best,
            worstOrderType = worst,
        )
    }

    private fun List<Double>.averageOrZero(): Double = if (isEmpty()) 0.0 else average()
}
