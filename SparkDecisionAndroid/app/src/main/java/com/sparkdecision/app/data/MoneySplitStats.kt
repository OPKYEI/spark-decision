package com.sparkdecision.app.data

import com.sparkdecision.app.domain.Settings
import java.util.Calendar
import java.util.Date

enum class StatsPeriod(val label: String) {
    Day("Today"), Week("This week"), Month("This month")
}

/**
 * Period-bounded money split. Generalizes the older TodayStats so the Trips screen can flip
 * between Day / Week / Month with a single component.
 */
data class MoneySplitStats(
    val period: StatsPeriod,
    val grossPay: Double,
    val gasReserve: Double,
    val carReserve: Double,
    val taxReserve: Double,
    val safeToSpend: Double,
    val actualMiles: Double,
    val activeMinutes: Int,
    val completedTrips: Int,
) {
    companion object {
        fun empty(period: StatsPeriod) = MoneySplitStats(
            period, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 0
        )

        fun from(trips: List<Trip>, period: StatsPeriod, settings: Settings, now: Date = Date()): MoneySplitStats {
            val filtered = trips.filter { isInPeriod(it.endTimestamp, period, now.time) }
            if (filtered.isEmpty()) return empty(period)

            val gross = filtered.sumOf { it.pay }
            val miles = filtered.sumOf { it.actualMiles ?: 0.0 }
            val gas = miles * (settings.gasPricePerGallon / settings.mpg)
            val totalVehicle = miles * settings.vehicleCostPerMile
            val car = (totalVehicle - gas).coerceAtLeast(0.0)
            val profit = gross - totalVehicle
            val tax = if (settings.taxReserveEnabled)
                (profit * settings.taxReservePercent).coerceAtLeast(0.0)
            else 0.0
            val safe = profit - tax
            val activeMin = filtered.sumOf { it.actualMinutes }

            return MoneySplitStats(
                period = period,
                grossPay = gross,
                gasReserve = gas,
                carReserve = car,
                taxReserve = tax,
                safeToSpend = safe,
                actualMiles = miles,
                activeMinutes = activeMin,
                completedTrips = filtered.size,
            )
        }

        private fun isInPeriod(epochMs: Long, period: StatsPeriod, nowMs: Long): Boolean {
            val a = Calendar.getInstance().apply { timeInMillis = epochMs }
            val b = Calendar.getInstance().apply { timeInMillis = nowMs }
            return when (period) {
                StatsPeriod.Day ->
                    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
                StatsPeriod.Week ->
                    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                        a.get(Calendar.WEEK_OF_YEAR) == b.get(Calendar.WEEK_OF_YEAR)
                StatsPeriod.Month ->
                    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                        a.get(Calendar.MONTH) == b.get(Calendar.MONTH)
            }
        }
    }
}
