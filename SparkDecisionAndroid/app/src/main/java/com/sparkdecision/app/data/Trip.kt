package com.sparkdecision.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trips")
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    // What Spark showed at offer time
    val pay: Double,
    val shownMiles: Double,
    val shownMinutes: Int,
    val stops: Int,
    val orderType: String,

    // Trip lifecycle
    val startTimestamp: Long,
    val endTimestamp: Long,
    val odometerStart: Double?,
    val odometerEnd: Double?,

    // Captured at trip end
    val gasPricePerGallon: Double,
    val decisionScore: Int,
    val worthIt: Boolean,
    val notes: String,

    /** v3 schema: sub-phase timestamps captured during the trip. Nullable on legacy rows. */
    val arrivedAtStoreAt: Long? = null,
    val leftStoreAt: Long? = null,
    /** Comma-separated epoch millis, one per delivery drop-off, in arrival order. */
    val dropOffTimestamps: String = "",
    /** Normalized destination area key, matched against the return_distances cache. Null on legacy rows. */
    val destinationAreaKey: String? = null,
    /** Measured return leg in miles (actualMiles − sparkMiles). Null when not calculable. */
    val measuredReturnMiles: Double? = null,
) {
    val actualMinutes: Int
        get() = ((endTimestamp - startTimestamp) / 60_000L).toInt().coerceAtLeast(0)

    val actualMiles: Double?
        get() = if (odometerStart != null && odometerEnd != null && odometerEnd >= odometerStart)
            odometerEnd - odometerStart else null

    val payPerHour: Double
        get() = if (actualMinutes > 0) pay / (actualMinutes / 60.0) else 0.0

    val payPerActualMile: Double?
        get() = actualMiles?.let { if (it > 0) pay / it else null }

    val dropOffMillis: List<Long>
        get() = dropOffTimestamps
            .split(',')
            .mapNotNull { it.trim().toLongOrNull() }
}
