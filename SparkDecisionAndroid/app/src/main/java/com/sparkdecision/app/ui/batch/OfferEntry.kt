package com.sparkdecision.app.ui.batch

import com.sparkdecision.app.domain.OfferInput

/**
 * String-backed offer fields so empty inputs render correctly. Converted to OfferInput at
 * compute time. Each entry has a stable id so list re-orders don't lose focus.
 */
data class OfferEntry(
    val id: Long,
    // v3.8: all numeric fields default to empty so the user is never ranking against bogus
    // placeholder data they forgot to overwrite. Validity gates downstream will mark blank
    // entries as NEEDS_REVIEW until filled in.
    val pay: String = "",
    val stops: String = "",
    val sparkMiles: String = "",
    val sparkMinutes: String = "",
    val extraMinutes: String = "",
    val orderType: String = "",
    val shopping: Boolean = false,
    val apartment: Boolean = false,
    val roundTrip: Boolean = true,
    /** v4.1 Section D3: optional destination area display name for return-leg resolution. */
    val destinationArea: String = "",
    /** Toggled per-card to expand the inline editor on Ranked screen. */
    val expanded: Boolean = false,
    /** Light packages — single-bag handoffs; halves per-drop time and drop-off penalty. */
    val lightPackages: Boolean = false,
) {
    fun toInput(): OfferInput = OfferInput(
        pay = pay.toDoubleOrNull() ?: 0.0,
        stops = stops.toIntOrNull() ?: 1,
        sparkMiles = sparkMiles.toDoubleOrNull() ?: 0.0,
        sparkMinutes = sparkMinutes.toIntOrNull() ?: 0,
        extraMinutes = extraMinutes.toIntOrNull() ?: 0,
        // v4: shopping is derived from orderType. If the toggle is on but orderType is blank,
        // synthesise "Shopping" so the type-aware time model fires correctly.
        orderType = when {
            orderType.isNotBlank() -> orderType
            shopping -> "Shopping"
            else -> ""
        },
        apartment = apartment,
        roundTrip = roundTrip,
        lightPackages = lightPackages,
    )

    /** Identity tuple used to dedupe OCR results across multiple screenshots. */
    val dedupeKey: Triple<String, Pair<String, String>, String>
        get() = Triple(
            pay.trim(),
            sparkMiles.trim() to sparkMinutes.trim(),
            stops.trim(),
        )
}
