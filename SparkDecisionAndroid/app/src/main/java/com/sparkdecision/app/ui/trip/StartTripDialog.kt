package com.sparkdecision.app.ui.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.PendingOfferStart
import com.sparkdecision.app.ui.Format

/**
 * Dialog launched when the user taps a verdict notification. Pre-fills the offer details from
 * the notification's intent extras (read-only display), prompts for a starting odometer
 * reading (required for accurate calibration), and on confirm creates an [ActiveTrip] via the
 * provided [onStart] callback.
 *
 * Designed as a [AlertDialog] rather than a full screen so it floats over the current tab —
 * the user can still see Captures or whatever else they had open.
 */
@Composable
fun StartTripDialog(
    pending: PendingOfferStart,
    activeAlreadyExists: Boolean,
    onStart: (ActiveTrip) -> Unit,
    onDismiss: () -> Unit,
) {
    var odoText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (activeAlreadyExists) "End current trip first?" else "Start trip?",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            if (activeAlreadyExists) {
                Text(
                    "A trip is already in progress. End it from the banner above the bottom " +
                        "nav before starting a new one. This offer is preserved — you can tap " +
                        "the notification again after ending the current trip.",
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${pending.decisionLabel} · ${Format.money(pending.pay)}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "${"%.1f".format(pending.miles)} mi · ${pending.minutes} min · " +
                            "${if (pending.stops == 1) "1 stop" else "${pending.stops} stops"}" +
                            if (pending.orderType.isNotBlank()) " · ${pending.orderType}" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = odoText,
                        onValueChange = { odoText = it; error = null },
                        label = { Text("Starting odometer (required)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        "Once you tap Start, a banner appears above the bottom nav. Tap it to " +
                            "log when you arrive at the store, leave the store, reach each " +
                            "drop-off, and return.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (activeAlreadyExists) {
                Button(onClick = onDismiss) { Text("OK") }
            } else {
                Button(onClick = {
                    val odo = odoText.toDoubleOrNull()
                    when {
                        odo == null -> error = "Enter a number."
                        odo < 0 -> error = "Odometer can't be negative."
                        else -> onStart(
                            ActiveTrip(
                                pay = pending.pay,
                                shownMiles = pending.miles,
                                shownMinutes = pending.minutes,
                                stops = pending.stops.coerceAtLeast(1),
                                orderType = pending.orderType.ifBlank { "Delivery" },
                                decisionScore = pending.decisionScore,
                                startTimestamp = System.currentTimeMillis(),
                                odometerStart = odo,
                            )
                        )
                    }
                }) { Text("Start trip") }
            }
        },
        dismissButton = {
            if (!activeAlreadyExists) {
                TextButton(onClick = onDismiss) { Text("Not now") }
            }
        },
        shape = RoundedCornerShape(20.dp),
    )
}
