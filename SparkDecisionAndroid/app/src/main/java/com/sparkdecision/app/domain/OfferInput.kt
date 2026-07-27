package com.sparkdecision.app.domain

/**
 * Raw fields the user (or accessibility parser) provides about a Spark offer.
 * Used by both Single and Batch modes.
 *
 * v4: `shopping` is now a derived property from `orderType` via [OrderType]. Pass `orderType`
 * explicitly; the `shopping` convenience property is kept so call sites that read it compile
 * without change. Remove any `shopping = …` constructor argument from callers — it's computed.
 */
data class OfferInput(
    val pay: Double = 0.0,
    val stops: Int = 1,
    val sparkMiles: Double = 0.0,
    val sparkMinutes: Int = 0,
    val extraMinutes: Int = 0,
    val orderType: String = "",
    val apartment: Boolean = false,
    val roundTrip: Boolean = true,
    /**
     * Pre-resolved return distance for this offer's destination area.
     * null = use the default chain (geocode → DEFAULT_RETURN_DISTANCE_MILES).
     * Populated by the accessibility service once the area-name cache is wired up (Section 0).
     */
    val resolvedReturnMiles: Double? = null,
    /** Source label for the resolved return distance — shown in UI as "measured" / "est." */
    val resolvedReturnSource: String = "default",
    /**
     * Light-package flag. When true every drop-off is a quick handoff (single bag, under
     * 2 min). Halves the per-drop time in the UNKNOWN-type plausibility floor and halves
     * the drop-off risk penalty in scoring. The fatigue-limit warning chip is unchanged —
     * that's about tiredness, not per-stop speed.
     */
    val lightPackages: Boolean = false,
) {
    val orderTypeEnum: OrderType get() = orderType.toOrderType()

    /** Convenience alias kept for backward compat with call sites that read this. */
    val shopping: Boolean get() = orderTypeEnum == OrderType.SHOPPING

    /**
     * v3.19: Spark counts the Walmart pickup as stop #1 — so its "9 stops" really means
     * 8 actual delivery drop-offs. Floored at 1 to defend against parser misses.
     */
    val dropOffs: Int get() = (stops - 1).coerceAtLeast(1)
}
