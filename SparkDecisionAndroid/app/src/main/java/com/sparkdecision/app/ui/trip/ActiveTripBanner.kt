package com.sparkdecision.app.ui.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.ActiveTripStore
import com.sparkdecision.app.ui.Format
import kotlinx.coroutines.delay

/**
 * Persistent banner shown above the bottom nav whenever an [ActiveTrip] exists.
 *
 * The banner is always one line. Tapping it opens a bottom sheet with the phase-advance
 * buttons (At store, Left store, Arrived at drop-off N of M, End trip). The bottom sheet is
 * the workspace; the banner is the live status indicator + tap target.
 *
 * Phase progression:
 *   1. Trip started (`startTimestamp` set) → show "Drive to store"
 *   2. arrivedAtStoreAt set → "At store / shopping"
 *   3. leftStoreAt set → "Drive to drop-off ${nextDropOffIndex + 1} of $stops"
 *   4. dropOffMillis.size == stops → "Drive back to start"
 *   5. (End trip) → trip is closed in the DB and banner disappears.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveTripBanner(onEnd: (ActiveTrip, Double) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ActiveTripStore(ctx) }
    val activeTrip by store.state.collectAsStateWithLifecycle()
    val trip = activeTrip ?: return

    var sheetOpen by remember { mutableStateOf(false) }
    val phase = currentPhase(trip)

    // Tick once a second so the elapsed clock keeps moving.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val elapsedSec = ((now - trip.startTimestamp) / 1000L).coerceAtLeast(0L)
    val elapsedText = "%d:%02d:%02d".format(elapsedSec / 3600, (elapsedSec / 60) % 60, elapsedSec % 60)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { sheetOpen = true },
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.LocalShipping,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    Format.money(trip.pay) + " · " + phase.label(trip),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    "Tap to log next phase · $elapsedText elapsed",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }

    if (sheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = sheetState,
        ) {
            ActiveTripSheetContent(
                trip = trip,
                store = store,
                onEnd = { endOdo ->
                    onEnd(trip, endOdo)
                    sheetOpen = false
                },
                onClose = { sheetOpen = false },
            )
        }
    }
}

@Composable
private fun ActiveTripSheetContent(
    trip: ActiveTrip,
    store: ActiveTripStore,
    onEnd: (Double) -> Unit,
    onClose: () -> Unit,
) {
    val phase = currentPhase(trip)
    var endOdoText by remember { mutableStateOf("") }
    var showEndPrompt by remember { mutableStateOf(false) }
    var endOdoError by remember { mutableStateOf<String?>(null) }
    var showCancelConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Active trip · ${Format.money(trip.pay)}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "${"%.1f".format(trip.shownMiles)} mi quoted · ${trip.shownMinutes} min · " +
                "${if (trip.stops == 1) "1 stop" else "${trip.stops} stops"}" +
                if (trip.orderType.isNotBlank()) " · ${trip.orderType}" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        trip.odometerStart?.let {
            Text(
                "Starting odometer: ${"%.1f".format(it)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("Phases", style = MaterialTheme.typography.labelLarge)
        PhaseRow("Start", true, "Trip started")
        PhaseRow(
            "Arrived at store",
            trip.arrivedAtStoreAt != null,
            trip.arrivedAtStoreAt?.let { Format.shortTime(it) },
        )
        PhaseRow(
            "Left the store",
            trip.leftStoreAt != null,
            trip.leftStoreAt?.let { Format.shortTime(it) },
        )
        trip.dropOffMillis.forEachIndexed { idx, t ->
            PhaseRow("Drop-off ${idx + 1} of ${trip.stops}", true, Format.shortTime(t))
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (showEndPrompt) {
            Text(
                "Enter your ending odometer reading.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = endOdoText,
                onValueChange = { endOdoText = it; endOdoError = null },
                label = { Text("Ending odometer") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                ),
            )
            endOdoError?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val v = endOdoText.toDoubleOrNull()
                        when {
                            v == null -> endOdoError = "Enter a number."
                            trip.odometerStart != null && v < trip.odometerStart ->
                                endOdoError = "End odometer can't be less than start (${"%.1f".format(trip.odometerStart)})."
                            else -> onEnd(v)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Save trip") }
                OutlinedButton(
                    onClick = { showEndPrompt = false; endOdoError = null },
                ) { Text("Back") }
            }
        } else {
            when (phase) {
                Phase.PRE_STORE -> Button(
                    onClick = { store.markArrivedAtStore() },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("I'm at the store") }

                Phase.AT_STORE -> Button(
                    onClick = { store.markLeftStore() },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Left the store") }

                Phase.EN_ROUTE_TO_DROPOFF -> Button(
                    onClick = { store.markDropOff() },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Arrived at drop-off ${trip.nextDropOffIndex + 1} of ${trip.stops}")
                }

                Phase.HEADING_HOME -> Button(
                    onClick = { showEndPrompt = true },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("End trip (back at start)") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) {
                    Text("Hide")
                }
                TextButton(onClick = { showCancelConfirm = true }) {
                    Text("Cancel trip")
                }
            }
        }
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            title = { Text("Cancel this trip?") },
            text = {
                Text(
                    "This discards all the timestamps and odometer readings for this trip — " +
                        "no trip row is written. Use this only if you didn't actually start " +
                        "driving (e.g. tapped Start by mistake).",
                )
            },
            confirmButton = {
                Button(onClick = {
                    store.clear()
                    showCancelConfirm = false
                    onClose()
                }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) { Text("Keep tracking") }
            },
        )
    }
}

@Composable
private fun PhaseRow(label: String, done: Boolean, when_: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(10.dp),
            shape = RoundedCornerShape(50),
            color = if (done) Color(0xFF1FAA59) else MaterialTheme.colorScheme.outline,
        ) {}
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        when_?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private enum class Phase(private val pre: String) {
    PRE_STORE("Drive to store"),
    AT_STORE("At store"),
    EN_ROUTE_TO_DROPOFF("Drive to drop-off"),
    HEADING_HOME("Heading home");

    fun label(trip: ActiveTrip): String = when (this) {
        PRE_STORE -> pre
        AT_STORE -> pre
        EN_ROUTE_TO_DROPOFF -> "Drive to drop-off ${trip.nextDropOffIndex + 1}/${trip.stops}"
        HEADING_HOME -> pre
    }
}

private fun currentPhase(trip: ActiveTrip): Phase = when {
    trip.arrivedAtStoreAt == null -> Phase.PRE_STORE
    trip.leftStoreAt == null -> Phase.AT_STORE
    !trip.allDropOffsDone -> Phase.EN_ROUTE_TO_DROPOFF
    else -> Phase.HEADING_HOME
}
