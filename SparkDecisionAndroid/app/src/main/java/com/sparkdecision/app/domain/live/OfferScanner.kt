package com.sparkdecision.app.domain.live

import com.sparkdecision.app.ocr.ParsedOffer

/** Plain copy of one accessibility node, so card parsing runs (and is tested) on the JVM. */
class UiNode(
    val text: String = "",
    val desc: String = "",
    val children: List<UiNode> = emptyList(),
) {
    fun allText(): String = buildString { appendTo(this) }

    private fun appendTo(sb: StringBuilder) {
        if (text.isNotBlank()) sb.appendLine(text)
        if (desc.isNotBlank() && desc != text) sb.appendLine(desc)
        children.forEach { it.appendTo(sb) }
    }
}

/**
 * Finds offer cards in a screen tree. Each card is anchored on its Accept button.
 *
 * Unlike the v4 parser, "Acceptance rate" is not an anchor, and a card can never grow large
 * enough to include a second offer's button, so one card cannot borrow another's numbers.
 */
object OfferScanner {
    private val PAY = Regex("""\$\s*(\d{1,3}(?:[.,]\d{1,2})?)""")
    private val STOPS = Regex("""(\d+)\s*stops?\b""", RegexOption.IGNORE_CASE)
    private val MILES = Regex("""(\d+(?:\.\d+)?)\s*mi(?:les)?\b""", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("""(\d+)\s*min(?:ute)?s?\b""", RegexOption.IGNORE_CASE)
    private val ACCEPT = Regex("""\baccept\b""", RegexOption.IGNORE_CASE)
    private val STORE_LINE = Regex("walmart|supercenter|pick ?up|store", RegexOption.IGNORE_CASE)
    private val ORDER_TYPES = listOf("Express Shopping", "Shopping", "Curbside", "Express", "Delivery")
    private const val MAX_BUTTON_LABEL = 40

    fun isAcceptLabel(label: String): Boolean =
        label.length <= MAX_BUTTON_LABEL && ACCEPT.containsMatchIn(label)

    fun hasAcceptButton(root: UiNode): Boolean =
        isAcceptLabel(root.text) || isAcceptLabel(root.desc) || root.children.any { hasAcceptButton(it) }

    /** True when the screen shows money and distance, whether or not a card could be read. */
    fun looksLikeOfferScreen(root: UiNode): Boolean {
        val all = root.allText()
        return PAY.containsMatchIn(all) && MILES.containsMatchIn(all)
    }

    fun scan(root: UiNode, knownAreas: Collection<String> = emptyList()): List<ParsedOffer> {
        val paths = mutableListOf<List<UiNode>>()
        collectAnchors(root, emptyList(), paths)
        val anchorsUnder = HashMap<UiNode, Int>()
        paths.forEach { path -> path.forEach { anchorsUnder[it] = (anchorsUnder[it] ?: 0) + 1 } }

        return paths.mapNotNull { path ->
            var best: ParsedOffer? = null
            // Walk from the button outwards, only through containers holding this one button.
            for (node in path.asReversed()) {
                if (anchorsUnder[node] != 1) break
                val found = extract(node.allText(), knownAreas) ?: continue
                val current = best
                if (current == null) {
                    best = found
                } else if (found.pay == current.pay) {
                    // A wider container may add fields the inner one lacked.
                    best = current.copy(
                        stops = current.stops ?: found.stops,
                        miles = current.miles ?: found.miles,
                        minutes = current.minutes ?: found.minutes,
                        orderType = current.orderType ?: found.orderType,
                        destinationArea = current.destinationArea ?: found.destinationArea,
                    )
                }
                if (best?.stops != null && best?.orderType != null) break
            }
            best
        }
    }

    /** Paths (root → button) to the innermost nodes labelled Accept. */
    private fun collectAnchors(node: UiNode, parents: List<UiNode>, out: MutableList<List<UiNode>>): Boolean {
        val path = parents + node
        var inChild = false
        node.children.forEach { if (collectAnchors(it, path, out)) inChild = true }
        if (inChild) return true
        if (isAcceptLabel(node.text) || isAcceptLabel(node.desc)) {
            out += path
            return true
        }
        return false
    }

    private fun extract(raw: String, knownAreas: Collection<String>): ParsedOffer? {
        val pay = PAY.find(raw)?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull()
            ?.takeIf { it > 0 } ?: return null
        val miles = MILES.find(raw)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0 }
        val minutes = MINUTES.find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
        if (miles == null && minutes == null) return null
        return ParsedOffer(
            pay = pay,
            stops = STOPS.find(raw)?.groupValues?.get(1)?.toIntOrNull(),
            miles = miles,
            minutes = minutes,
            orderType = ORDER_TYPES.firstOrNull { raw.contains(it, ignoreCase = true) },
            rawText = raw.take(2000),
            destinationArea = findArea(raw, knownAreas),
        )
    }

    /** Last known town named on the card, ignoring the pickup/store line. */
    fun findArea(raw: String, knownAreas: Collection<String>): String? {
        val longestFirst = knownAreas.sortedByDescending { it.length }
        return raw.lines().asReversed()
            .filterNot { STORE_LINE.containsMatchIn(it) }
            .firstNotNullOfOrNull { line ->
                longestFirst.firstOrNull {
                    Regex("""\b${Regex.escape(it)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)
                }
            }
    }
}
