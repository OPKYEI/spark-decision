package com.sparkdecision.app.data

import androidx.room.ColumnInfo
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
    /**
     * v3.10/v3.11: true once the user committed to this offer via the Start Trip dialog
     * (notification tap → confirm). v3.11 dropped the auto-detection-via-accessibility path
     * that broke v3.10 — only the explicit dialog-confirm flow sets this.
     *
     * @ColumnInfo(defaultValue = "0") is REQUIRED here — without it, Room's strict schema
     * validation rejects the v3→v4 migration (which adds the column with DEFAULT 0) because
     * the entity expects no default clause. That mismatch threw IllegalStateException on
     * first DB access, silently broke handleOffer in the accessibility service, and killed
     * verdict notifications entirely in v3.10. With the annotation, Room's expected schema
     * matches what the migration actually produces.
     */
    @ColumnInfo(defaultValue = "0")
    val accepted: Boolean = false,
)
