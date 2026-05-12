package com.sparkdecision.app.service

import android.view.accessibility.AccessibilityNodeInfo
import com.sparkdecision.app.ocr.ParsedOffer

/**
 * Walks a Spark offer-screen accessibility tree and extracts ParsedOffer cards.
 *
 * Strategy:
 *   1. Find every ACCEPT button. Each one anchors one offer card.
 *   2. Walk up its parents until the subtree contains a "$X.XX" amount — that's the card root.
 *   3. Collect every text node in that subtree, regex-extract pay/stops/miles/min/order
 *      independently from the joined text. Spark sometimes splits the route line into
 *      separate accessibility nodes ("2 stops", "5.6 miles", "16 mins"), so we look up each
 *      field independently rather than requiring a single-line route match.
 *
 * Field-specific regex requirements (the suffix words "stops", "miles"/"mi", "min/mins")
 * keep us from picking up unrelated numbers like notification timestamps ("3m") or
 * countdown timers ("0:50").
 *
 * If no ACCEPT button is found we fall back to scanning the whole window — covers preview
 * screens that don't render per-card buttons.
 */
object OfferAccessibilityParser {

    private val PAY = Regex("""\$\s*(\d{1,3}(?:[.,]\d{1,2})?)""")
    private val STOPS = Regex("""(\d+)\s*stops?\b""", RegexOption.IGNORE_CASE)
    private val MILES = Regex("""(\d+(?:\.\d+)?)\s*mi(?:les)?\b""", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("""(\d+)\s*min(?:ute)?s?\b""", RegexOption.IGNORE_CASE)

    private val ORDER_TYPES = listOf(
        "Express Shopping", "Shopping", "Curbside", "Express", "Delivery"
    )

    fun parse(root: AccessibilityNodeInfo?): List<ParsedOffer> {
        if (root == null) return emptyList()
        val acceptNodes = mutableListOf<AccessibilityNodeInfo>()
        collectByText(root, "accept", acceptNodes)

        // v3.4: removed the "no Accept button → scan the whole window" fallback. That
        // fallback would opportunistically match any `$X.XX ... X mi ... X min` pattern in
        // the window — including Spark's "no offers right now" screen, residual cards from
        // earlier, or any other text on screen — and report it as a fresh offer. Real Spark
        // offer cards always have an ACCEPT button as their anchor; if we don't see one,
        // there's no offer to parse.
        if (acceptNodes.isEmpty()) return emptyList()

        val cards = mutableListOf<ParsedOffer>()
        val seen = mutableSetOf<String>()
        for (accept in acceptNodes) {
            val cardRoot = findCardRoot(accept) ?: continue
            val card = extract(cardRoot) ?: continue
            val sig = "${card.pay}|${card.miles}|${card.minutes}|${card.stops}"
            if (seen.add(sig)) cards += card
        }
        return cards
    }

    private fun findCardRoot(accept: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = accept
        var depth = 0
        while (current != null && depth < 12) {
            if (PAY.containsMatchIn(collectAllText(current))) return current
            current = current.parent
            depth++
        }
        return null
    }

    private fun collectByText(
        node: AccessibilityNodeInfo,
        needle: String,
        out: MutableList<AccessibilityNodeInfo>,
    ) {
        val txt = (node.text?.toString().orEmpty() + " " +
            node.contentDescription?.toString().orEmpty()).lowercase()
        if (txt.contains(needle)) out += node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectByText(child, needle, out)
        }
    }

    private fun collectAllText(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        walk(node) { sb.append(it).append('\n') }
        return sb.toString()
    }

    private fun walk(node: AccessibilityNodeInfo?, sink: (String) -> Unit) {
        if (node == null) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let(sink)
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(sink)
        for (i in 0 until node.childCount) {
            walk(node.getChild(i), sink)
        }
    }

    /**
     * Extract a card. Confidence gate: require pay AND (miles OR minutes) — not all four.
     * Without that minimum, this is probably random app chrome.
     */
    private fun extract(cardRoot: AccessibilityNodeInfo): ParsedOffer? {
        val raw = collectAllText(cardRoot)
        val pay = PAY.find(raw)?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()
        val stops = STOPS.find(raw)?.groupValues?.get(1)?.toIntOrNull()
        val miles = MILES.find(raw)?.groupValues?.get(1)?.toDoubleOrNull()
        val minutes = MINUTES.find(raw)?.groupValues?.get(1)?.toIntOrNull()
        val orderType = ORDER_TYPES.firstOrNull { raw.contains(it, ignoreCase = true) }

        // Strict positive-value gate. Spark UI (and our own Captures cards if accidentally
        // scanned) can produce literal "$0.00" / "0 mi" / "0 min" strings; treating those as
        // valid extractions produced spurious "REVIEW · $0.00" notifications. Anything zero
        // or negative means we either failed to find a real value or we're scanning the
        // wrong screen — drop it.
        if (pay == null || pay <= 0.0) return null
        if ((miles == null || miles <= 0.0) && (minutes == null || minutes <= 0)) return null
        // If miles parsed as zero, treat as missing rather than as "0 miles". Same for minutes.
        val cleanMiles = miles?.takeIf { it > 0.0 }
        val cleanMinutes = minutes?.takeIf { it > 0 }

        return ParsedOffer(
            pay = pay,
            stops = stops,
            miles = cleanMiles,
            minutes = cleanMinutes,
            orderType = orderType,
            rawText = raw.take(2000),
        )
    }
}
