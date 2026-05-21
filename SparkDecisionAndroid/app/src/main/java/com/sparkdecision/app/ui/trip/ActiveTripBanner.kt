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
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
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
    // v3.15: shared singleton (was `ActiveTripStore(ctx)` per-callsite, which gave the
    // banner its own MutableStateFlow — clearing from elsewhere didn't propagate here).
    val store = remember { ActiveTripStore.get(ctx) }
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

@OptIn(ExperimentalMaterial3Api::class)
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
    /** Phase being edited. null = no editor. Identified by enum so we know which setter to call. */
    var editingPhase by remember { mutableStateOf<EditablePhase?>(null) }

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
                "${if (trip.totalDropOffs == 1) "1 drop-off" else "${trip.totalDropOffs} drop-offs"}" +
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Phases", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(
                "Tap any time to adjust",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PhaseRow("Start", true, "Trip started", onClick = null)
        PhaseRow(
            "Arrived at store",
            trip.arrivedAtStoreAt != null,
            trip.arrivedAtStoreAt?.let { Format.shortTime(it) },
            onClick = if (trip.arrivedAtStoreAt != null) {
                { editingPhase = EditablePhase.ArrivedAtStore }
            } else null,
        )
        PhaseRow(
            "Left the store",
            trip.leftStoreAt != null,
            trip.leftStoreAt?.let { Format.shortTime(it) },
            onClick = if (trip.leftStoreAt != null) {
                { editingPhase = EditablePhase.LeftStore }
            } else null,
        )
        trip.dropOffMillis.forEachIndexed { idx, t ->
            PhaseRow(
                "Drop-off ${idx + 1} of ${trip.totalDropOffs}",
                true,
                Format.shortTime(t),
                onClick = { editingPhase = EditablePhase.DropOff(idx) },
            )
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
                    Text("Arrived at drop-off ${trip.nextDropOffIndex + 1} of ${trip.totalDropOffs}")
                }

                Phase.HEADING_HOME -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // v3.20: recovery path for when Spark's offer card under-reported stops
                    // (or our parser missed one). Without this, a misparsed 2-stop offer that
                    // turns out to have 3 actual drop-offs forces an early End-trip after
                    // drop-off 1; user loses the rest of the route's sub-phase timestamps.
                    OutlinedButton(
                        onClick = { store.addUnexpectedDropOff() },
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("There's another drop-off") }
                    Button(
                        onClick = { showEndPrompt = true },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("End trip (back at start)") }
                }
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

    editingPhase?.let { phaseBeingEdited ->
        val originalEpoch = when (phaseBeingEdited) {
            EditablePhase.ArrivedAtStore -> trip.arrivedAtStoreAt
            EditablePhase.LeftStore -> trip.leftStoreAt
            is EditablePhase.DropOff -> trip.dropOffMillis.getOrNull(phaseBeingEdited.index)
        } ?: return@let
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = originalEpoch }
        val pickerState = rememberTimePickerState(
            initialHour = cal.get(java.util.Calendar.HOUR_OF_DAY),
            initialMinute = cal.get(java.util.Calendar.MINUTE),
            is24Hour = false,
        )
        AlertDialog(
            onDismissRequest = { editingPhase = null },
            title = { Text("Adjust phase time") },
            text = {
                Column {
                    Text(
                        "Originally recorded at ${Format.shortTime(originalEpoch)}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(8.dp))
                    TimePicker(state = pickerState)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val newEpoch = java.util.Calendar.getInstance().apply {
                        timeInMillis = originalEpoch
                        set(java.util.Calendar.HOUR_OF_DAY, pickerState.hour)
                        set(java.util.Calendar.MINUTE, pickerState.minute)
                        set(java.util.Calendar.SECOND, 0)
                        set(java.util.Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    when (val p = phaseBeingEdited) {
                        EditablePhase.ArrivedAtStore -> store.setArrivedAtStoreAt(newEpoch)
                        EditablePhase.LeftStore -> store.setLeftStoreAt(newEpoch)
                        is EditablePhase.DropOff -> store.setDropOffAt(p.index, newEpoch)
                    }
                    editingPhase = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingPhase = null }) { Text("Cancel") }
            },
        )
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
private fun PhaseRow(label: String, done: Boolean, when_: String?, onClick: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier,
    ) {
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

private sealed interface EditablePhase {
    data object ArrivedAtStore : EditablePhase
    data object LeftStore : EditablePhase
    data class DropOff(val index: Int) : EditablePhase
}

private enum class Phase(private val pre: String) {
    PRE_STORE("Drive to store"),
    AT_STORE("At store"),
    EN_ROUTE_TO_DROPOFF("Drive to drop-off"),
    HEADING_HOME("Heading home");

    fun label(trip: ActiveTrip): String = when (this) {
        PRE_STORE -> pre
        AT_STORE -> pre
        EN_ROUTE_TO_DROPOFF -> "Drive to drop-off ${trip.nextDropOffIndex + 1}/${trip.totalDropOffs}"
        HEADING_HOME -> pre
    }
}

private fun currentPhase(trip: ActiveTrip): Phase = when {
    trip.arrivedAtStoreAt == null -> Phase.PRE_STORE
    trip.leftStoreAt == null -> Phase.AT_STORE
    !trip.allDropOffsDone -> Phase.EN_ROUTE_TO_DROPOFF
    else -> Phase.HEADING_HOME
}
