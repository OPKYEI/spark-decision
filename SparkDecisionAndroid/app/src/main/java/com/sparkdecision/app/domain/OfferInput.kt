package com.sparkdecision.app.domain

/**
 * Raw fields the user (or OCR) provides about a Spark offer.
 * Used by both Single and Batch modes.
 */
data class OfferInput(
    val pay: Double = 0.0,
    val stops: Int = 1,
    val sparkMiles: Double = 0.0,
    val sparkMinutes: Int = 0,
    val extraMinutes: Int = 0,
    val orderType: String = "",
    val shopping: Boolean = false,
    val apartment: Boolean = false,
    val roundTrip: Boolean = true,
) {
    /**
     * v3.19: Spark counts the Walmart pickup as stop #1 — so its "9 stops" really means
     * 8 actual delivery drop-offs. All math + UI should use drop-offs, not raw stops.
     * Floored at 1 to defend against parser misses where stops < 2.
     */
    val dropOffs: Int get() = (stops - 1).coerceAtLeast(1)
}
// Note: `heavy` and `badWeather` were dropped in v3.2. The accessibility auto-capture path
// hardcoded both to false (no way to detect them from the offer card) and the manual-entry
// toggles in Single mode were rarely used. Removing them simplifies the input surface
// without changing real verdict accuracy.

