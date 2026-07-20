package com.sparkdecision.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@Entity(tableName = "return_distances")
data class ReturnDistance(
    /** Normalized key: lowercase, trimmed, punctuation stripped. */
    @PrimaryKey val areaKey: String,
    /** Display name as seen on the offer card or entered manually. */
    val displayName: String,
    /** Best current return-leg estimate in miles (store → this area). */
    val returnMiles: Double,
    /** "MEASURED" | "GEOCODED" | "MANUAL" */
    val source: String,
    /** Number of measured trips folded in. */
    val sampleCount: Int,
    val updatedAt: Long,
)

fun normalizeAreaKey(raw: String): String =
    raw.lowercase().trim().replace(Regex("[^a-z0-9 ]"), "").replace(Regex("\\s+"), " ")

/**
 * Haversine formula — great-circle distance in miles between two lat/lon points.
 */
fun haversinemiles(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 3958.8 // Earth radius in miles
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return r * 2 * asin(sqrt(a))
}
