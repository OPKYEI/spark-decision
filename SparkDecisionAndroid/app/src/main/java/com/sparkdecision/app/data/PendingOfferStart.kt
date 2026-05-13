package com.sparkdecision.app.data

import android.content.Intent

/**
 * Carries the minimal offer details from a notification tap (in [com.sparkdecision.app.MainActivity])
 * to the Start Trip dialog in the UI layer. Intent extras are the transport; this is the typed
 * shape we operate on.
 */
data class PendingOfferStart(
    val pay: Double,
    val miles: Double,
    val minutes: Int,
    val stops: Int,
    val orderType: String,
    val decisionScore: Int,
    val decisionLabel: String,
) {
    companion object {
        private const val EXTRA_PAY = "spark_decision.offer.pay"
        private const val EXTRA_MILES = "spark_decision.offer.miles"
        private const val EXTRA_MINUTES = "spark_decision.offer.minutes"
        private const val EXTRA_STOPS = "spark_decision.offer.stops"
        private const val EXTRA_ORDER_TYPE = "spark_decision.offer.orderType"
        private const val EXTRA_SCORE = "spark_decision.offer.score"
        private const val EXTRA_DECISION = "spark_decision.offer.decision"

        /** True if the intent carries the full offer payload from a notification tap. */
        fun isPresentIn(intent: Intent?): Boolean =
            intent != null && intent.hasExtra(EXTRA_PAY) && intent.hasExtra(EXTRA_MILES)

        fun fromIntent(intent: Intent): PendingOfferStart? {
            if (!intent.hasExtra(EXTRA_PAY)) return null
            return PendingOfferStart(
                pay = intent.getDoubleExtra(EXTRA_PAY, 0.0),
                miles = intent.getDoubleExtra(EXTRA_MILES, 0.0),
                minutes = intent.getIntExtra(EXTRA_MINUTES, 0),
                stops = intent.getIntExtra(EXTRA_STOPS, 1),
                orderType = intent.getStringExtra(EXTRA_ORDER_TYPE).orEmpty(),
                decisionScore = intent.getIntExtra(EXTRA_SCORE, 0),
                decisionLabel = intent.getStringExtra(EXTRA_DECISION).orEmpty(),
            )
        }

        fun writeTo(
            intent: Intent,
            pay: Double,
            miles: Double,
            minutes: Int,
            stops: Int,
            orderType: String,
            decisionScore: Int,
            decisionLabel: String,
        ) {
            intent.putExtra(EXTRA_PAY, pay)
            intent.putExtra(EXTRA_MILES, miles)
            intent.putExtra(EXTRA_MINUTES, minutes)
            intent.putExtra(EXTRA_STOPS, stops)
            intent.putExtra(EXTRA_ORDER_TYPE, orderType)
            intent.putExtra(EXTRA_SCORE, decisionScore)
            intent.putExtra(EXTRA_DECISION, decisionLabel)
        }
    }
}
