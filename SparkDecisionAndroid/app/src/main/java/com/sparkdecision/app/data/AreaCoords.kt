package com.sparkdecision.app.data

import android.content.Context

/**
 * In-memory map of locality → coordinates, parsed once from assets/area_coords.csv
 * (name,lat,lon; ~54 localities around the store). Keys are normalized via
 * [normalizeAreaKey] so lookups tolerate case/punctuation drift in area names.
 */
object AreaCoords {
    data class Area(val displayName: String, val lat: Double, val lon: Double)

    @Volatile private var cached: Map<String, Area>? = null

    fun load(context: Context): Map<String, Area> =
        cached ?: synchronized(this) {
            cached ?: parse(context).also { cached = it }
        }

    fun displayNames(context: Context): List<String> =
        load(context).values.map { it.displayName }.sorted()

    private fun parse(context: Context): Map<String, Area> = try {
        context.applicationContext.assets.open("area_coords.csv").bufferedReader().useLines { lines ->
            lines.drop(1)
                .mapNotNull { line ->
                    val parts = line.split(',')
                    if (parts.size < 3) return@mapNotNull null
                    val name = parts[0].trim()
                    val lat = parts[1].trim().toDoubleOrNull() ?: return@mapNotNull null
                    val lon = parts[2].trim().toDoubleOrNull() ?: return@mapNotNull null
                    val key = normalizeAreaKey(name)
                    if (key.isBlank()) return@mapNotNull null
                    key to Area(name, lat, lon)
                }
                .toMap()
        }
    } catch (_: Exception) {
        emptyMap()
    }
}
