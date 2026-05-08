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
    val heavy: Boolean = false,
    val apartment: Boolean = false,
    val badWeather: Boolean = false,
    val roundTrip: Boolean = true,
)
