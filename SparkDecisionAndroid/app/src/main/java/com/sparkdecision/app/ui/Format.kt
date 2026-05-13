package com.sparkdecision.app.ui

import java.util.Locale

object Format {
    fun money(x: Double): String = String.format(Locale.US, "$%.2f", x)
    fun rate(x: Double): String = String.format(Locale.US, "$%.2f/hr", x)
    fun miles(x: Double): String = String.format(Locale.US, "%.1f mi", x)
    fun minutes(x: Int): String = "$x min"
    fun stops(x: Int): String = if (x == 1) "1 stop" else "$x stops"

    private val shortTimeFormat by lazy {
        java.text.SimpleDateFormat("h:mm a", Locale.US)
    }
    fun shortTime(epochMs: Long): String = shortTimeFormat.format(java.util.Date(epochMs))

    /** Use these in place of money/rate/etc. when the underlying input is missing. */
    fun moneyOrDash(x: Double, valid: Boolean): String = if (valid) money(x) else "--"
    fun rateOrDash(x: Double, valid: Boolean): String = if (valid) rate(x) else "--"

    /**
     * Settings-style number formatting. Trims trailing zeros so a stored 0.7250000238418579
     * displays as 0.725, not the float-roundtripped junk.
     */
    fun number(x: Double, maxFractionDigits: Int = 3): String {
        val rounded = String.format(Locale.US, "%.${maxFractionDigits}f", x)
        // Strip trailing zeros (and a trailing dot) so 4.75 stays 4.75 but 26.0 stays 26.0.
        val trimmed = rounded.trimEnd('0').trimEnd('.')
        return if (trimmed.isEmpty() || trimmed == "-") "0" else trimmed
    }
}

// Backwards-compat shorthands.
fun money(x: Double): String = Format.money(x)
fun rate(x: Double): String = Format.rate(x)
