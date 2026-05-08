package com.sparkdecision.app.ui.batch

import com.sparkdecision.app.domain.Decision

enum class RankFilter(val label: String) {
    All("All"),
    Accept("Accept"),
    Maybe("Maybe"),
    Reject("Reject"),
    NeedsReview("Needs review"),
    ;

    fun matches(decision: Decision): Boolean = when (this) {
        All -> true
        Accept -> decision == Decision.ACCEPT
        Maybe -> decision == Decision.MAYBE
        Reject -> decision == Decision.REJECT
        NeedsReview -> decision == Decision.NEEDS_REVIEW
    }
}
