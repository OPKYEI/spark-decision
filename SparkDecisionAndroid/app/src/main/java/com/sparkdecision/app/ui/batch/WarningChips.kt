package com.sparkdecision.app.ui.batch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sparkdecision.app.ui.theme.decisionColors

enum class ChipKind { Good, Warn, Neutral }
data class WarningChip(val label: String, val kind: ChipKind)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WarningChips(chips: List<String>, modifier: Modifier = Modifier) {
    if (chips.isEmpty()) return
    val typed = chips.map { typeOf(it) }
    val c = decisionColors()
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        typed.forEach { chip ->
            val (bg, fg) = when (chip.kind) {
                ChipKind.Good -> c.acceptBg to c.onAccept
                ChipKind.Warn -> c.maybeBg to c.onMaybe
                ChipKind.Neutral -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
            }
            AssistChip(
                onClick = {},
                enabled = false,
                label = { Text(chip.label, style = MaterialTheme.typography.labelMedium) },
                colors = AssistChipDefaults.assistChipColors(
                    disabledContainerColor = bg,
                    disabledLabelColor = fg,
                ),
                border = null,
            )
        }
    }
}

private val GOOD = setOf("Best value", "Good \$/mile")
private val WARN = setOf(
    "Needs OCR review", "Missing miles", "Missing minutes",
    "Low \$/mile", "Low profit", "High miles", "Long route",
    "Too many drop-offs",
)

private fun typeOf(label: String): WarningChip = when (label) {
    in GOOD -> WarningChip(label, ChipKind.Good)
    in WARN -> WarningChip(label, ChipKind.Warn)
    else -> WarningChip(label, ChipKind.Neutral)
}
