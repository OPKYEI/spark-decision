package com.sparkdecision.app.domain.live

import com.sparkdecision.app.ocr.ParsedOffer
import kotlin.math.abs

/**
 * Remembers every offer seen recently. The accessibility tree only holds the cards currently
 * on screen, so without this a list of five offers is ranked two at a time.
 */
class OfferBoard(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ttlMs: Long = 60_000L,
) {
    private class Entry(var offer: ParsedOffer, var seenAt: Long)

    private val entries = mutableListOf<Entry>()

    fun update(visible: List<ParsedOffer>): List<ParsedOffer> {
        val now = clockMs()
        entries.removeAll { now - it.seenAt > ttlMs }
        val touched = mutableSetOf<Entry>()
        for (offer in visible) {
            val match = entries.firstOrNull { it !in touched && samePrice(it.offer, offer) && sameRoute(it.offer, offer) }
            if (match != null) {
                match.offer = merge(match.offer, offer)
                match.seenAt = now
                touched += match
            } else {
                Entry(offer, now).also { entries += it; touched += it }
            }
        }
        // A route that reappears at a new price replaces its old, off-screen copy.
        entries.removeAll { old ->
            old !in touched && touched.any { sameRoute(it.offer, old.offer) && !samePrice(it.offer, old.offer) && fullRoute(old.offer) }
        }
        return entries.map { it.offer }
    }

    fun clear() = entries.clear()

    private fun samePrice(a: ParsedOffer, b: ParsedOffer) = abs((a.pay ?: 0.0) - (b.pay ?: 0.0)) < 0.005

    private fun fullRoute(o: ParsedOffer) = o.miles != null && o.stops != null

    private fun <T> agree(a: T?, b: T?) = a == null || b == null || a == b

    private fun sameRoute(a: ParsedOffer, b: ParsedOffer) =
        agree(a.miles, b.miles) && agree(a.stops, b.stops) && agree(a.orderType, b.orderType)

    private fun merge(old: ParsedOffer, new: ParsedOffer) = new.copy(
        stops = new.stops ?: old.stops,
        miles = new.miles ?: old.miles,
        minutes = new.minutes ?: old.minutes,
        orderType = new.orderType ?: old.orderType,
        destinationArea = new.destinationArea ?: old.destinationArea,
    )
}
