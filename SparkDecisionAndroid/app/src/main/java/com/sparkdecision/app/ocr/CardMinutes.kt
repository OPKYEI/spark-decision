package com.sparkdecision.app.ocr

/** Trip time on an offer card, including hours: "1 hr 25 min" is 85, not 25. */
object CardMinutes {
    private val TIME = Regex(
        """\b(\d{1,2})\s*(?:hours?|hrs?|h)\b(?:\s*,?\s*(?:and\s+)?(\d{1,2})\s*(?:minutes?|mins?|m)\b)?""" +
            """|\b(\d+)\s*(?:minutes?|mins?)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun find(raw: String): Int? {
        val g = TIME.find(raw)?.groupValues ?: return null
        return if (g[1].isNotEmpty()) g[1].toInt() * 60 + (g[2].toIntOrNull() ?: 0) else g[3].toIntOrNull()
    }
}
