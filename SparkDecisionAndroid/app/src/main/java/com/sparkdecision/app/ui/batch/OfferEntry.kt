package com.sparkdecision.app.ui.batch

import com.sparkdecision.app.domain.OfferInput

/**
 * String-backed offer fields so empty inputs render correctly. Converted to OfferInput at
 * compute time. Each entry has a stable id so list re-orders don't lose focus.
 */
data class OfferEntry(
    val id: Long,
    val pay: String = "",
    val stops: String = "1",
    val sparkMiles: String = "",
    val sparkMinutes: String = "",
    val extraMinutes: String = "0",
    val orderType: String = "",
    val shopping: Boolean = false,
    val heavy: Boolean = false,
    val apartment: Boolean = false,
    val badWeather: Boolean = false,
    val roundTrip: Boolean = true,
    /** Toggled per-card to expand the inline editor on Ranked screen. */
    val expanded: Boolean = false,
) {
    fun toInput(): OfferInput = OfferInput(
        pay = pay.toDoubleOrNull() ?: 0.0,
        stops = stops.toIntOrNull() ?: 1,
        sparkMiles = sparkMiles.toDoubleOrNull() ?: 0.0,
        sparkMinutes = sparkMinutes.toIntOrNull() ?: 0,
        extraMinutes = extraMinutes.toIntOrNull() ?: 0,
        orderType = orderType,
        shopping = shopping,
        heavy = heavy,
        apartment = apartment,
        badWeather = badWeather,
        roundTrip = roundTrip,
    )

    /** Identity tuple used to dedupe OCR results across multiple screenshots. */
    val dedupeKey: Triple<String, Pair<String, String>, String>
        get() = Triple(
            pay.trim(),
            sparkMiles.trim() to sparkMinutes.trim(),
            stops.trim(),
        )
}
