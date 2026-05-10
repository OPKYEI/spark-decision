package com.sparkdecision.app.domain.live

/**
 * The decision the [LiveVerdictEngine] produces for the live verdict notification.
 *
 *   Keep            — do nothing; current notification (if any) stays.
 *   PostOrUpdate    — post or update the notification with this content. Also write capture rows.
 *   Cancel          — cancel the live verdict notification.
 */
sealed interface LiveVerdictCommand {

    data object Keep : LiveVerdictCommand

    data class PostOrUpdate(
        val ranked: List<RankedLiveOffer>,
        val screenSignature: String,
        /** True when there was no live verdict before this — caller should buzz/alert the user. */
        val isFreshScreen: Boolean,
        /** Caller should write capture rows for these offers (signature differs from previous). */
        val captureThisScreen: Boolean,
    ) : LiveVerdictCommand

    data class Cancel(val reason: String) : LiveVerdictCommand
}
