package com.sparkdecision.app.ocr

import com.google.mlkit.vision.text.Text

/**
 * Parses ML Kit Text into one-or-more ParsedOffer cards.
 *
 * Strategy: clusters lines into vertical bands using bounding-box Y, then scans each band
 * for the canonical field patterns Spark uses on its offer cards.
 */
object OfferTextParser {

    private val PAY = Regex("""\$\s*(\d{1,3}(?:[.,]\d{1,2})?)""")
    private val STOPS = Regex("""(\d+)\s*stops?""", RegexOption.IGNORE_CASE)
    private val MILES = Regex("""(\d+(?:\.\d+)?)\s*mi(?:les)?\b""", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("""(\d+)\s*min(?:ute)?s?\b""", RegexOption.IGNORE_CASE)

    // Order-type tokens to look for, longest-first so "Express Shopping" matches before "Shopping".
    private val ORDER_TYPES = listOf(
        "Express Shopping",
        "Shopping",
        "Curbside",
        "Express",
        "Delivery",
    )

    fun parseCards(text: Text): List<ParsedOffer> {
        val lines = text.textBlocks
            .flatMap { it.lines }
            .filter { it.boundingBox != null }
            .sortedBy { it.boundingBox!!.top }

        if (lines.isEmpty()) return emptyList()

        // Cluster lines into vertical bands. A new band starts when the Y gap between
        // consecutive lines is larger than 1.6× the median line height — Spark cards are
        // always separated by visibly more whitespace than the line height inside a card.
        val heights = lines.mapNotNull { it.boundingBox?.height() }.sorted()
        val medianHeight = if (heights.isEmpty()) 30 else heights[heights.size / 2]
        val gapThreshold = (medianHeight * 1.6).toInt().coerceAtLeast(40)

        val bands = mutableListOf<MutableList<Text.Line>>()
        var current = mutableListOf<Text.Line>()
        var lastBottom: Int? = null
        for (line in lines) {
            val box = line.boundingBox!!
            val gap = lastBottom?.let { box.top - it } ?: 0
            if (current.isNotEmpty() && gap > gapThreshold) {
                bands += current
                current = mutableListOf()
            }
            current += line
            lastBottom = box.bottom
        }
        if (current.isNotEmpty()) bands += current

        val cards = bands.mapNotNull { parseBand(it) }
        if (cards.isNotEmpty()) return cards

        // Fallback: maybe the screenshot only contained one card, or banding misfired.
        // Try parsing the whole text as a single card, but only return it if at least
        // pay was found.
        return listOfNotNull(parseBand(lines))
    }

    private fun parseBand(band: List<Text.Line>): ParsedOffer? {
        val raw = band.joinToString("\n") { it.text }
        val pay = PAY.find(raw)?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()
        val stops = STOPS.find(raw)?.groupValues?.get(1)?.toIntOrNull()
        val miles = MILES.find(raw)?.groupValues?.get(1)?.toDoubleOrNull()
        val minutes = MINUTES.find(raw)?.groupValues?.get(1)?.toIntOrNull()
        val orderType = ORDER_TYPES.firstOrNull { raw.contains(it, ignoreCase = true) }

        // Only treat this band as a card if at least one Spark-specific signal is present —
        // otherwise it might be the screen header or a notification.
        val hasSignal = pay != null || miles != null || minutes != null || stops != null
        if (!hasSignal) return null

        return ParsedOffer(
            pay = pay,
            stops = stops,
            miles = miles,
            minutes = minutes,
            orderType = orderType,
            rawText = raw,
        )
    }
}
