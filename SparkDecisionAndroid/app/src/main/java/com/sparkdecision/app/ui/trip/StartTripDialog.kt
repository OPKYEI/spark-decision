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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.AreaCoords
import com.sparkdecision.app.data.PendingOfferStart
import com.sparkdecision.app.data.ReturnDistanceResolver
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.components.DestinationAreaDropdown
import com.sparkdecision.app.ui.components.ToggleRow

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

    // v4.1 Section D4: optional destination area — lets trip-end odometer data feed the
    // measured return-distance cache.
    val ctx = LocalContext.current
    val settings by SettingsStore.get(ctx).state.collectAsStateWithLifecycle()
    var destinationArea by remember { mutableStateOf("") }
    var endsNearHome by remember { mutableStateOf(false) }
    val areaCoords = remember(ctx) { AreaCoords.load(ctx) }
    val returnCache by remember(ctx) {
        AppDatabase.get(ctx).returnDistanceDao().observeAll()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val areaOptions = remember(areaCoords, returnCache) {
        (areaCoords.values.map { it.displayName } + returnCache.map { it.displayName })
            .distinct().sorted()
    }
    val resolvedReturn = remember(destinationArea, returnCache, settings) {
        ReturnDistanceResolver.resolveFromLoaded(destinationArea, returnCache, areaCoords, settings)
    }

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
                            com.sparkdecision.app.ui.Format.dropOffsFromStops(pending.stops) +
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
                    DestinationAreaDropdown(
                        value = destinationArea,
                        options = areaOptions,
                        onSelect = { destinationArea = it },
                    )
                    if (resolvedReturn != null) {
                        Text(
                            "Return leg: ~${"%.1f".format(resolvedReturn.miles)} mi (${resolvedReturn.source})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ToggleRow(
                        label = "Ends near home (don't count return leg as cost)",
                        on = endsNearHome,
                        onToggle = { endsNearHome = !endsNearHome },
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
                                destinationArea = destinationArea.ifBlank { null },
                                endsNearHome = endsNearHome,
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
