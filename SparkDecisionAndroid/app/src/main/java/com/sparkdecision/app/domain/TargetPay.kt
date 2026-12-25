package com.sparkdecision.app.domain

/** Smallest pay (to the next $0.50) at which this same route would score ACCEPT. */
fun acceptAtPay(input: OfferInput, settings: Settings, calibration: Calibration = Calibration.NONE): Double? {
    var pay = 0.5
    while (pay <= 500.0) {
        val candidate = input.copy(pay = pay)
        if (scoreOffer(candidate, candidate.metrics(settings, calibration), settings).decision == Decision.ACCEPT) return pay
        pay += 0.5
    }
    return null
}
