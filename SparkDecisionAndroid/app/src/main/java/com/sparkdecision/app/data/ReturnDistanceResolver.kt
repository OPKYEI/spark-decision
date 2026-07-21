package com.sparkdecision.app.data

import android.content.Context
import com.sparkdecision.app.domain.Settings

/** A resolved return-leg estimate plus the source label carried into OfferInput/OfferMetrics. */
data class ResolvedReturn(val miles: Double, val source: String)

/**
 * Resolution chain for the return leg (last drop-off → back to store):
 *   1. Cache hit — MEASURED/MANUAL entries are the driver's own data and always win;
 *      GEOCODED cache entries are prior step-3 results.
 *   2. Compute from the bundled area_coords.csv: haversine(store, area) × ruralRoadFactor,
 *      then upsert into the cache as GEOCODED so the next lookup is a cache hit.
 *   3. null — caller falls back to the Settings default scenario chain (best/normal/worst).
 */
class ReturnDistanceResolver(context: Context) {
    private val appContext = context.applicationContext
    private val dao get() = AppDatabase.get(appContext).returnDistanceDao()

    suspend fun resolve(areaName: String?, settings: Settings): ResolvedReturn? {
        if (areaName.isNullOrBlank()) return null
        val key = normalizeAreaKey(areaName)
        if (key.isBlank()) return null

        dao.get(key)?.let { return ResolvedReturn(it.returnMiles, sourceLabel(it.source)) }

        val area = AreaCoords.load(appContext)[key] ?: return null
        val miles = geocodedMiles(area, settings)
        dao.upsert(
            ReturnDistance(
                areaKey = key,
                displayName = area.displayName,
                returnMiles = miles,
                source = "GEOCODED",
                sampleCount = 0,
                updatedAt = System.currentTimeMillis(),
            )
        )
        return ResolvedReturn(miles, "geocoded")
    }

    companion object {
        /**
         * Pure variant for compose screens that already observe the cache as state — same
         * precedence as [resolve] but no database writes, so it can run inside remember{}.
         */
        fun resolveFromLoaded(
            areaName: String?,
            cache: List<ReturnDistance>,
            areas: Map<String, AreaCoords.Area>,
            settings: Settings,
        ): ResolvedReturn? {
            if (areaName.isNullOrBlank()) return null
            val key = normalizeAreaKey(areaName)
            if (key.isBlank()) return null
            cache.firstOrNull { it.areaKey == key }?.let {
                return ResolvedReturn(it.returnMiles, sourceLabel(it.source))
            }
            val area = areas[key] ?: return null
            return ResolvedReturn(geocodedMiles(area, settings), "geocoded")
        }

        private fun geocodedMiles(area: AreaCoords.Area, settings: Settings): Double =
            haversinemiles(settings.storeLatitude, settings.storeLongitude, area.lat, area.lon) *
                settings.ruralRoadFactor

        private fun sourceLabel(source: String): String = when (source.uppercase()) {
            "MEASURED" -> "measured"
            "MANUAL" -> "manual"
            else -> "geocoded"
        }
    }
}
