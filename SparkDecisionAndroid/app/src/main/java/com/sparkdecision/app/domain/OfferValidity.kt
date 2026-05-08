package com.sparkdecision.app.domain

/**
 * Per-field validation for an offer. An offer with any missing required field can't be ranked
 * meaningfully — pay/0 miles would produce nonsense like $1825/hour. The list of missing field
 * names ("miles", "minutes", "pay", "stops") feeds the UI directly.
 */
data class OfferValidity(val missing: List<String>) {
    val isValid: Boolean get() = missing.isEmpty()
}

fun OfferInput.validity(): OfferValidity {
    val missing = buildList {
        if (pay <= 0.0) add("pay")
        if (sparkMiles <= 0.0) add("miles")
        if (sparkMinutes <= 0) add("minutes")
        if (stops <= 0) add("stops")
    }
    return OfferValidity(missing)
}
