package com.sparkdecision.app.ocr

/**
 * The result of OCR-parsing one offer card. Any field can be null if OCR couldn't find it,
 * which is why the user gets to correct each value before ranking.
 */
data class ParsedOffer(
    val pay: Double?,
    val stops: Int?,
    val miles: Double?,
    val minutes: Int?,
    val orderType: String?,
    val rawText: String,
    /**
     * v4.1: destination area name if the parser could extract it (pending Section-0 node
     * dump findings — always null until area extraction lands). Feeds the return-distance
     * resolver in the auto-capture path.
     */
    val destinationArea: String? = null,
)
