package com.sparkdecision.app.ui.batch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sparkdecision.app.ui.components.DestinationAreaDropdown
import com.sparkdecision.app.ui.components.LabeledNumberField
import com.sparkdecision.app.ui.components.LabeledTextField
import com.sparkdecision.app.ui.components.ToggleRow

/**
 * Inline editor used both in Review mode and on a per-card basis when the user taps Edit on a
 * compact ranked card. Lays the fields out in a compact two-column grid.
 */
@Composable
fun OfferEditor(
    entry: OfferEntry,
    onChange: (OfferEntry) -> Unit,
    modifier: Modifier = Modifier,
    areaOptions: List<String> = emptyList(),
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LabeledNumberField("Pay ($)", entry.pay, { onChange(entry.copy(pay = it)) }, Modifier.weight(1f))
            LabeledNumberField("Stops", entry.stops, { onChange(entry.copy(stops = it)) }, Modifier.weight(1f), decimal = false)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LabeledNumberField("Spark miles", entry.sparkMiles, { onChange(entry.copy(sparkMiles = it)) }, Modifier.weight(1f))
            LabeledNumberField("Spark minutes", entry.sparkMinutes, { onChange(entry.copy(sparkMinutes = it)) }, Modifier.weight(1f), decimal = false)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LabeledNumberField("Extra min", entry.extraMinutes, { onChange(entry.copy(extraMinutes = it)) }, Modifier.weight(1f), decimal = false)
            LabeledTextField("Order type", entry.orderType, { onChange(entry.copy(orderType = it)) }, Modifier.weight(1f), placeholder = "Shopping / Curbside / …")
        }

        DestinationAreaDropdown(
            value = entry.destinationArea,
            options = areaOptions,
            onSelect = { onChange(entry.copy(destinationArea = it)) },
        )

        Text("Conditions", style = MaterialTheme.typography.labelLarge)
        ToggleRow("Round-trip miles (Spark × 2)", entry.roundTrip) { onChange(entry.copy(roundTrip = !entry.roundTrip)) }
        ToggleRow("Shopping order", entry.shopping) { onChange(entry.copy(shopping = !entry.shopping)) }
        ToggleRow("Apartment / confusing drop-off", entry.apartment) { onChange(entry.copy(apartment = !entry.apartment)) }
        ToggleRow("Light packages (quick handoffs — halves drop-off time & penalty)", entry.lightPackages) { onChange(entry.copy(lightPackages = !entry.lightPackages)) }
    }
}
