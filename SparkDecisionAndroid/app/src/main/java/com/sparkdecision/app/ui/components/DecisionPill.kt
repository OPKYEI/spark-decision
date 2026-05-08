package com.sparkdecision.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.ui.theme.decisionColors

@Composable
fun DecisionPill(decision: Decision, modifier: Modifier = Modifier) {
    val c = decisionColors()
    val (bg, fg, label) = when (decision) {
        Decision.ACCEPT -> Triple(c.acceptBg, c.onAccept, "ACCEPT")
        Decision.MAYBE -> Triple(c.maybeBg, c.onMaybe, "MAYBE")
        Decision.REJECT -> Triple(c.rejectBg, c.onReject, "REJECT")
        Decision.NEEDS_REVIEW -> Triple(c.reviewBg, c.onReview, "NEEDS REVIEW")
    }
    Surface(
        modifier = modifier,
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
