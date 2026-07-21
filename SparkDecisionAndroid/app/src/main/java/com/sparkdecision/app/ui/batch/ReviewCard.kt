package com.sparkdecision.app.ui.batch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sparkdecision.app.domain.validity
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.theme.decisionColors

@Composable
fun ReviewCard(
    index: Int,
    entry: OfferEntry,
    onChange: (OfferEntry) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    areaOptions: List<String> = emptyList(),
) {
    val v = entry.toInput().validity()
    val c = decisionColors()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Offer ${index + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val pay = entry.pay.toDoubleOrNull()
                if (pay != null && pay > 0) {
                    Text(
                        " · ${Format.money(pay)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (entry.orderType.isNotBlank()) {
                    Text(
                        " · ${entry.orderType}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete")
                }
            }

            if (!v.isValid) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.maybeBg,
                    contentColor = c.onMaybe,
                ) {
                    Text(
                        "Needs review · missing ${v.missing.joinToString(", ")}",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            OfferEditor(entry, onChange, areaOptions = areaOptions)
        }
    }
}
