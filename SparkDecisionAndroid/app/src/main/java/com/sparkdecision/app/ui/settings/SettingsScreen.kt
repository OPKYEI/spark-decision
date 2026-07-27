package com.sparkdecision.app.ui.settings

import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.data.ReturnDistance
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Settings
import com.sparkdecision.app.service.LogCapture
import com.sparkdecision.app.service.SparkAccessibilityService
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.components.LabeledNumberField
import com.sparkdecision.app.ui.components.ToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(contentPadding: PaddingValues) {
    val ctx = LocalContext.current
    val store = remember { SettingsStore.get(ctx) }
    val settings by store.state.collectAsStateWithLifecycle()

    var gas by remember(settings.gasPricePerGallon) {
        mutableStateOf(Format.number(settings.gasPricePerGallon, 2))
    }
    var mpg by remember(settings.mpg) {
        mutableStateOf(Format.number(settings.mpg, 1))
    }
    var vehicle by remember(settings.vehicleCostPerMile) {
        mutableStateOf(Format.number(settings.vehicleCostPerMile, 3))
    }
    var extra by remember(settings.defaultExtraShoppingMinutes) {
        mutableStateOf(settings.defaultExtraShoppingMinutes.toString())
    }
    var taxPctText by remember(settings.taxReservePercent) {
        mutableStateOf(Format.number(settings.taxReservePercent * 100, 1))
    }

    // v4 scoring thresholds
    var acceptPph by remember(settings.acceptProfitPerHour) {
        mutableStateOf(Format.number(settings.acceptProfitPerHour, 2))
    }
    var maybePph by remember(settings.maybeProfitPerHour) {
        mutableStateOf(Format.number(settings.maybeProfitPerHour, 2))
    }
    var minProfit by remember(settings.minAbsoluteProfitAccept) {
        mutableStateOf(Format.number(settings.minAbsoluteProfitAccept, 2))
    }
    var maxPenalty by remember(settings.maxStopPenalty) {
        mutableStateOf(settings.maxStopPenalty.toString())
    }
    var maxDrops by remember(settings.maxDropOffs) {
        mutableStateOf(settings.maxDropOffs.toString())
    }

    // v4 return distance
    var storeLat by remember(settings.storeLatitude) {
        mutableStateOf(Format.number(settings.storeLatitude, 4))
    }
    var storeLon by remember(settings.storeLongitude) {
        mutableStateOf(Format.number(settings.storeLongitude, 4))
    }
    var roadFactor by remember(settings.ruralRoadFactor) {
        mutableStateOf(Format.number(settings.ruralRoadFactor, 2))
    }
    var retBest by remember(settings.returnMilesBest) {
        mutableStateOf(Format.number(settings.returnMilesBest, 1))
    }
    var retNormal by remember(settings.returnMilesNormal) {
        mutableStateOf(Format.number(settings.returnMilesNormal, 1))
    }
    var retWorst by remember(settings.returnMilesWorst) {
        mutableStateOf(Format.number(settings.returnMilesWorst, 1))
    }

    val calibration by CalibrationStore.state.collectAsStateWithLifecycle()

    fun commit(transform: (Settings) -> Settings) = store.update(transform)
    var showRestoreDialog by remember { mutableStateOf(false) }

    // v4 debug dump state
    var dumpArmed by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )

        // ── Cost assumptions ──────────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Cost assumptions", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Used to estimate gas cost and profit after vehicle cost. Update these whenever your real numbers change.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LabeledNumberField(
                    label = "Gas price ($/gal)",
                    value = gas,
                    onValueChange = {
                        gas = it
                        it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(gasPricePerGallon = v) } }
                    },
                )
                LabeledNumberField(
                    label = "Fuel economy (mpg)",
                    value = mpg,
                    onValueChange = {
                        mpg = it
                        it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(mpg = v) } }
                    },
                )
                LabeledNumberField(
                    label = "Vehicle cost estimate ($/mile)",
                    value = vehicle,
                    onValueChange = {
                        vehicle = it
                        it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(vehicleCostPerMile = v) } }
                    },
                )
                Text(
                    "Use \$0.65–\$0.80/mile for conservative profit. Lower values make offers " +
                        "look better than they really are. The IRS standard rate is \$0.67/mile.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ── Defaults for new offers ───────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Defaults for new offers", style = MaterialTheme.typography.titleMedium)
                LabeledNumberField(
                    label = "Default extra shopping minutes (manual entry only)",
                    value = extra,
                    decimal = false,
                    onValueChange = {
                        extra = it
                        it.toIntOrNull()?.let { v -> commit { s -> s.copy(defaultExtraShoppingMinutes = v) } }
                    },
                )
                Text(
                    "Auto-capture path always uses 0 — Spark's card already includes shop/load time.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToggleRow(
                    label = "Round-trip miles by default (Spark × 2)",
                    on = settings.defaultRoundTrip,
                ) { commit { it.copy(defaultRoundTrip = !it.defaultRoundTrip) } }
            }
        }

        // ── v4 Scoring thresholds ─────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Scoring thresholds", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Tune these for your market. ACCEPT requires profit/hr ≥ accept floor AND profit ≥ min profit. MAYBE requires profit/hr ≥ maybe floor. All other offers are REJECT.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledNumberField(
                        label = "ACCEPT profit/hr ($/hr)",
                        value = acceptPph,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            acceptPph = it
                            it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(acceptProfitPerHour = v) } }
                        },
                    )
                    LabeledNumberField(
                        label = "MAYBE profit/hr ($/hr)",
                        value = maybePph,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            maybePph = it
                            it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(maybeProfitPerHour = v) } }
                        },
                    )
                }
                LabeledNumberField(
                    label = "Min absolute profit for ACCEPT ($)",
                    value = minProfit,
                    onValueChange = {
                        minProfit = it
                        it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(minAbsoluteProfitAccept = v) } }
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledNumberField(
                        label = "Max stop penalty (pts)",
                        value = maxPenalty,
                        decimal = false,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            maxPenalty = it
                            it.toIntOrNull()?.let { v -> commit { s -> s.copy(maxStopPenalty = v) } }
                        },
                    )
                    LabeledNumberField(
                        label = "Fatigue warn (drop-offs)",
                        value = maxDrops,
                        decimal = false,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            maxDrops = it
                            it.toIntOrNull()?.let { v -> commit { s -> s.copy(maxDropOffs = v) } }
                        },
                    )
                }
                Text(
                    "Fatigue warning is informational only — it adds a chip to the card but does not change the score.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToggleRow(
                    label = "Gas-only mode (paid-off vehicle)",
                    on = settings.gasOnlyMode,
                ) { commit { it.copy(gasOnlyMode = !it.gasOnlyMode) } }
                if (settings.gasOnlyMode) {
                    Text(
                        "Profit/hr uses gas cost only — the full per-mile reserve is shown as a secondary number. " +
                            "All labels say \"profit (gas only)\" so you can always tell which mode is active.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // ── v4.1 Glossary — what the numbers mean ────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("What the numbers mean", style = MaterialTheme.typography.titleMedium)
                GlossaryEntry(
                    term = "Profit/hr",
                    definition = "The decision metric. Pay minus the full vehicle cost, divided by " +
                        "real time including the drive back to the store. This is the number the " +
                        "verdict is based on — compare it to your accept floor.",
                )
                GlossaryEntry(
                    term = "Gross/hr",
                    definition = "Pay divided by real time, before any car costs come out. It looks " +
                        "bigger than what you actually keep. Shown only for reference — never " +
                        "decide from it.",
                )
                GlossaryEntry(
                    term = "Cash after gas",
                    definition = "Pay minus gas only. Roughly what lands in your pocket today, but " +
                        "it ignores tires, maintenance, and depreciation your car is quietly " +
                        "spending.",
                )
                GlossaryEntry(
                    term = "Profit after car costs",
                    definition = "Pay minus the full per-mile vehicle cost (gas + wear + maintenance " +
                        "+ depreciation, using your Settings rate). The money the offer really " +
                        "leaves you with.",
                )
                GlossaryEntry(
                    term = "Real minutes",
                    definition = "Our time estimate for the whole job: Spark's card time plus the " +
                        "return drive, corrected when the card's minutes are implausibly low. " +
                        "All $/hr figures use this, not the card's minutes.",
                )
                GlossaryEntry(
                    term = "Return est. / measured",
                    definition = "Where the return-leg miles came from. \"est.\" is a default or " +
                        "map-based guess; \"measured\" is averaged from your own recorded trips " +
                        "to that area — measured always wins.",
                )
            }
        }

        // ── v4 Return distance ────────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Return distance", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Used to estimate the drive back to the store after all drop-offs. " +
                        "Measured return distances (recorded from your odometer) override " +
                        "all these defaults automatically.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Store location (for offline geocode)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledNumberField(
                        label = "Latitude",
                        value = storeLat,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            storeLat = it
                            it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(storeLatitude = v) } }
                        },
                    )
                    LabeledNumberField(
                        label = "Longitude",
                        value = storeLon,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            storeLon = it
                            it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(storeLongitude = v) } }
                        },
                    )
                }
                LabeledNumberField(
                    label = "Road factor (straight-line → road distance multiplier)",
                    value = roadFactor,
                    onValueChange = {
                        roadFactor = it
                        it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(ruralRoadFactor = v) } }
                    },
                )
                Text(
                    "Default scenario range (shown when no measured or geocoded value is available)",
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabeledNumberField(
                        label = "Best (mi)",
                        value = retBest,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            retBest = it
                            it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(returnMilesBest = v) } }
                        },
                    )
                    LabeledNumberField(
                        label = "Normal (mi)",
                        value = retNormal,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            retNormal = it
                            it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(returnMilesNormal = v) } }
                        },
                    )
                    LabeledNumberField(
                        label = "Worst (mi)",
                        value = retWorst,
                        modifier = Modifier.weight(1f),
                        onValueChange = {
                            retWorst = it
                            it.toDoubleOrNull()?.let { v -> commit { s -> s.copy(returnMilesWorst = v) } }
                        },
                    )
                }
            }
        }

        // ── v4.1 Cached return distances (Section D5) ────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Known destination areas", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Return-leg distances the app has measured, geocoded, or you've set by " +
                        "hand. Measured values (from your odometer) always win over geocoded " +
                        "estimates. Edit sets a manual override; delete falls back to geocode.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val returnDao = remember(ctx) { AppDatabase.get(ctx).returnDistanceDao() }
                val cachedAreas by returnDao.observeAll()
                    .collectAsStateWithLifecycle(initialValue = emptyList())
                var editingArea by remember { mutableStateOf<ReturnDistance?>(null) }
                val areaScope = rememberCoroutineScope()

                if (cachedAreas.isEmpty()) {
                    Text(
                        "Nothing cached yet. Areas appear here after you pick a destination " +
                            "area on an offer or finish a trip with odometer data.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                cachedAreas.forEach { area ->
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(area.displayName, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "~${"%.1f".format(area.returnMiles)} mi · " +
                                    area.source.lowercase() +
                                    if (area.sampleCount > 0) " · ${area.sampleCount} trips" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { editingArea = area }) { Text("Edit") }
                        TextButton(onClick = {
                            areaScope.launch(Dispatchers.IO) { returnDao.delete(area.areaKey) }
                        }) { Text("Delete") }
                    }
                }

                editingArea?.let { area ->
                    var milesText by remember(area.areaKey) {
                        mutableStateOf(Format.number(area.returnMiles, 1))
                    }
                    AlertDialog(
                        onDismissRequest = { editingArea = null },
                        title = { Text("Return miles for ${area.displayName}") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LabeledNumberField(
                                    label = "Return leg (mi)",
                                    value = milesText,
                                    onValueChange = { milesText = it },
                                )
                                Text(
                                    "Saved as a manual override — it wins over geocoded " +
                                        "estimates and stops auto-updating from trips.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        confirmButton = {
                            Button(onClick = {
                                val v = milesText.toDoubleOrNull()
                                if (v != null && v > 0) {
                                    areaScope.launch(Dispatchers.IO) {
                                        returnDao.upsert(
                                            area.copy(
                                                returnMiles = v,
                                                source = "MANUAL",
                                                updatedAt = System.currentTimeMillis(),
                                            )
                                        )
                                    }
                                    editingArea = null
                                }
                            }) { Text("Save") }
                        },
                        dismissButton = {
                            TextButton(onClick = { editingArea = null }) { Text("Cancel") }
                        },
                    )
                }
            }
        }

        // ── Tax reserve ───────────────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Tax reserve", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Set aside a fraction of profit-after-vehicle-cost for self-employment + " +
                        "income tax. Off by default. Drivers commonly use 20–30%.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToggleRow(
                    label = "Enable tax reserve",
                    on = settings.taxReserveEnabled,
                ) { commit { it.copy(taxReserveEnabled = !it.taxReserveEnabled) } }
                if (settings.taxReserveEnabled) {
                    LabeledNumberField(
                        label = "Tax reserve (%)",
                        value = taxPctText,
                        onValueChange = {
                            taxPctText = it
                            it.toDoubleOrNull()?.let { v ->
                                commit { s -> s.copy(taxReservePercent = (v / 100.0).coerceIn(0.0, 0.6)) }
                            }
                        },
                    )
                }
            }
        }

        // ── Auto-capture ──────────────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Auto-capture from Spark", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Reads pay / miles / minutes / stops directly from the Spark Driver " +
                        "offer screen as it appears, scores it, and posts a heads-up " +
                        "notification with the verdict — without any typing. Read-only; " +
                        "the app never taps anything in Spark.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Setup: tap Open accessibility settings, find Spark Decision in the " +
                        "list, switch it on, and confirm. You only need to do this once.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToggleRow(
                    label = "Enable auto-capture",
                    on = settings.autoCaptureEnabled,
                ) { commit { it.copy(autoCaptureEnabled = !it.autoCaptureEnabled) } }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { ctx.startActivity(intent) }
                    },
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Open accessibility settings") }
            }
        }

        // ── Learned calibration ───────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Learned calibration", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (calibration.hasData)
                        "Using ×${"%.2f".format(calibration.milesMultiplier)} miles multiplier and " +
                        "+${calibration.extraMinutes} min from ${calibration.sampleSize} of your trips. " +
                        "Turn this on to apply learned values instead of round-trip ×2."
                    else
                        "Not enough data yet. Need 10+ logged trips with both miles and minutes. " +
                        "When unlocked, replaces the round-trip ×2 multiplier and the default " +
                        "extra-minutes padding with values learned from your driving.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToggleRow(
                    label = "Use learned calibration",
                    on = settings.useLearnedCalibration,
                ) { commit { it.copy(useLearnedCalibration = !it.useLearnedCalibration) } }
            }
        }

        // ── Diagnostics ───────────────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Diagnostics", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Capture the recent app log and share it. No ADB or developer mode " +
                        "needed — the share sheet sends it via Phone Link, email, or any " +
                        "messaging app.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                var capturedLog by remember { mutableStateOf<String?>(null) }
                var capturing by remember { mutableStateOf(false) }
                val diagScope = rememberCoroutineScope()

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            capturing = true
                            diagScope.launch {
                                val text = withContext(Dispatchers.IO) { LogCapture.capture() }
                                capturedLog = text
                                capturing = false
                            }
                        },
                        enabled = !capturing,
                    ) {
                        Text(if (capturing) "Capturing…" else "Capture log")
                    }
                    OutlinedButton(
                        onClick = {
                            val text = capturedLog ?: return@OutlinedButton
                            LogCapture.shareLog(ctx, text)
                        },
                        enabled = capturedLog != null,
                    ) {
                        Text("Share")
                    }
                }

                capturedLog?.let { log ->
                    val lineCount = log.count { it == '\n' }
                    Text(
                        "$lineCount lines captured. Preview:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            log.lines().takeLast(20).joinToString("\n"),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .padding(10.dp)
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState())
                                .horizontalScroll(rememberScrollState()),
                        )
                    }
                    Text(
                        "Tap Share to send the full log.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // v4 Section 0: node tree dump for "Just For You" investigation.
                Spacer(Modifier.height(4.dp))
                Text("Node tree dump", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Arms the accessibility service to capture the full Spark offer screen layout " +
                        "on the next offer that appears. Dumps to Downloads/SparkDecision/ and logcat " +
                        "(tag SPARK_TREE). Use this to identify destination fields, tip amounts, or " +
                        "stable view IDs Spark doesn't show in its UI.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            SparkAccessibilityService.nodeDumpArmed.set(true)
                            dumpArmed = true
                            Toast.makeText(ctx, "Armed — open a Spark offer to dump", Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Text(if (dumpArmed) "Armed ✓" else "Arm dump")
                    }
                    OutlinedButton(
                        onClick = {
                            val f: File? = SparkAccessibilityService.lastDumpFile
                            if (f == null || !f.exists()) {
                                Toast.makeText(ctx, "No dump yet", Toast.LENGTH_SHORT).show()
                                return@OutlinedButton
                            }
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                ctx, "${ctx.packageName}.fileprovider", f
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, "Spark node dump ${f.name}")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(shareIntent, "Share dump"))
                        },
                        enabled = SparkAccessibilityService.lastDumpFile?.exists() == true,
                    ) {
                        Text("Share last dump")
                    }
                }
                if (dumpArmed) {
                    Text(
                        "Waiting for next Spark offer screen…",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // ── Restore defaults ──────────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Restore defaults", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Resets all settings to defaults. Trip history is not affected.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { showRestoreDialog = true }) {
                    Text("Restore")
                }
            }
        }

        // ── About ─────────────────────────────────────────────────────────────────────────────
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("About", style = MaterialTheme.typography.titleMedium)
                val pkgInfo = remember(ctx) {
                    runCatching {
                        ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                    }.getOrNull()
                }
                val versionName = pkgInfo?.versionName ?: "unknown"
                val versionCode = pkgInfo?.let {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P)
                        it.longVersionCode.toString()
                    else
                        @Suppress("DEPRECATION") it.versionCode.toString()
                } ?: "?"
                Text(
                    "Spark Decision",
                    style = MaterialTheme.typography.bodyLarge,
                )
                // Long-press arms the next-offer node-tree dump (Section 0 diagnostic).
                Text(
                    "Version $versionName (build $versionCode)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = {
                            SparkAccessibilityService.nodeDumpArmed.set(true)
                            dumpArmed = true
                            Toast.makeText(ctx, "Dump armed — open a Spark offer", Toast.LENGTH_SHORT).show()
                        },
                    ),
                )
                Text(
                    "Package: ${ctx.packageName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text("Where your data lives", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Trip log and captures are stored locally on this device. Android's " +
                        "Auto Backup automatically backs them up to your Google account " +
                        "periodically — so reinstalling the app on the SAME Google account " +
                        "restores your data. For cross-device portability, use the Share / " +
                        "Export CSV buttons on the Captures and Trips tabs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showRestoreDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreDialog = false },
            title = { Text("Restore default settings?") },
            text = {
                Text(
                    "This will reset all settings back to defaults. Your trip history is not affected."
                )
            },
            confirmButton = {
                Button(onClick = {
                    store.update { Settings.DEFAULT }
                    showRestoreDialog = false
                }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun GlossaryEntry(term: String, definition: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(term, style = MaterialTheme.typography.labelLarge)
        Text(
            definition,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
