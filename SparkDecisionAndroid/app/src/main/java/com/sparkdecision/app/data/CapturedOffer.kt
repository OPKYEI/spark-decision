package com.sparkdecision.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One offer captured by SparkAccessibilityService. Persisted so the user can review captures
 * later from inside the app without having to react in the moment.
 *
 * `decisionRaw` stores the [com.sparkdecision.app.domain.Decision] enum's name() — Room only
 * stores primitives natively, and we don't want a TypeConverter for a single column.
 */
@Entity(tableName = "captured_offers")
data class CapturedOffer(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val capturedAt: Long,
    val pay: Double,
    val stops: Int,
    val sparkMiles: Double,
    val sparkMinutes: Int,
    val orderType: String,
    val apartment: Boolean,
    val rawText: String,
    val decisionRaw: String,
    val score: Int,
    val payPerMile: Double,
    val payPerHour: Double,
    val cashAfterGas: Double,
    val profitAfterVehicleCost: Double,
)
