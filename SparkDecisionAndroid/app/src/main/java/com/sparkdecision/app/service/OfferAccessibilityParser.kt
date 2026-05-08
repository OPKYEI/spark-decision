package com.sparkdecision.app.service

import android.view.accessibility.AccessibilityNodeInfo
import com.sparkdecision.app.ocr.ParsedOffer

/**
 * Walks a Spark offer-screen accessibility tree and extracts ParsedOffer cards.
 *
 * Strategy:
 *   1. Find every ACCEPT button. Each one anchors one offer card.
 *   2. Walk up its parents until the subtree contains a "$X.XX" amount.
 *   3. Inside that subtree, locate the canonical "X stops · X.X miles · XX mins" line and
 *      pull stops/miles/minutes out *only* from that single label — never from elsewhere in
 *      the tree. Spark's offer screen has unrelated time strings (countdown timer, push
 *      notification age, "9m ago" stamps) that previously poisoned the minutes value.
 *   4. Pay + order type + apartment chip can come from anywhere in the card.
 *
 * If no ACCEPT button is found we fall back to scanning the whole tree for one route line.
 */
object OfferAccessibilityParser {

    private val PAY = Regex("""\$\s*(\d{1,3}(?:[.,]\d{1,2})?)""")

    /**
     * The defining route line: stops · miles · minutes, in any common separator.
     * Captures: 1=stops, 2=miles, 3=minutes. Stops/miles/mins must all appear together on
     * a single text node (which Spark renders them as) — not stitched together from
     * disparate labels.
     */
    private val ROUTE_LINE = Regex(
        """(\d+)\s*stops?\s*[•·\-–—]?\s*(\d+(?:\.\d+)?)\s*mi(?:les)?\s*[•·\-–—]?\s*(\d+)\s*min""",
        RegexOption.IGNORE_CASE,
    )

    private val ORDER_TYPES = listOf(
        "Express Shopping", "Shopping", "Curbside", "Express", "Delivery"
    )

    fun parse(root: AccessibilityNodeInfo?): List<ParsedOffer> {
        if (root == null) return emptyList()
        val acceptNodes = mutableListOf<AccessibilityNodeInfo>()
        collectByText(root, "accept", acceptNodes)

        val cards = mutableListOf<ParsedOffer>()
        val seen = mutableSetOf<String>()

        if (acceptNodes.isNotEmpty()) {
            for (accept in acceptNodes) {
                val cardRoot = findCardRoot(accept) ?: continue
                val card = extract(cardRoot) ?: continue
                val sig = "${card.pay}|${card.miles}|${card.minutes}|${card.stops}"
                if (seen.add(sig)) cards += card
            }
        }

        if (cards.isEmpty()) {
            extract(root)?.let { cards += it }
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
        val txt = (node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty())
            .lowercase()
        if (txt.contains(needle)) out += node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectByText(child, needle, out)
        }
    }

    /** Returns every distinct text/content-description string in the subtree, one per node. */
    private fun collectLabelLines(node: AccessibilityNodeInfo): List<String> {
        val out = mutableListOf<String>()
        walk(node) { out += it }
        return out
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
     * Extract a card. Requires the strict route line — without it we don't have enough
     * signal to call this an offer card.
     */
    private fun extract(cardRoot: AccessibilityNodeInfo): ParsedOffer? {
        val lines = collectLabelLines(cardRoot)
        val joined = lines.joinToString("\n")

        val routeMatch = ROUTE_LINE.find(joined) ?: return null
        val stops = routeMatch.groupValues[1].toIntOrNull() ?: return null
        val miles = routeMatch.groupValues[2].toDoubleOrNull() ?: return null
        val minutes = routeMatch.groupValues[3].toIntOrNull() ?: return null

        val pay = PAY.find(joined)?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()
            ?: return null

        val orderType = ORDER_TYPES.firstOrNull { joined.contains(it, ignoreCase = true) }

        return ParsedOffer(
            pay = pay,
            stops = stops,
            miles = miles,
            minutes = minutes,
            orderType = orderType,
            rawText = joined.take(2000),
        )
    }
}
