package com.sparkdecision.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Settings
import com.sparkdecision.app.service.LogCapture
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.components.LabeledNumberField
import com.sparkdecision.app.ui.components.ToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width

@Composable
fun SettingsScreen(contentPadding: PaddingValues) {
    val ctx = LocalContext.current
    val store = remember { SettingsStore.get(ctx) }
    val settings by store.state.collectAsStateWithLifecycle()

    // Initialize the editable text fields once from saved settings, then commit on every keystroke.
    // We use Format.number to round-trim trailing-zero float garbage from prefs (0.7250000... → 0.725).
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
    val calibration by CalibrationStore.state.collectAsStateWithLifecycle()

    fun commit(transform: (Settings) -> Settings) = store.update(transform)
    var showRestoreDialog by remember { mutableStateOf(false) }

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
                Text(
                    "Used to estimate profit after fuel, maintenance, tires, repairs, and depreciation.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Defaults for new offers", style = MaterialTheme.typography.titleMedium)
                LabeledNumberField(
                    label = "Default extra shopping minutes",
                    value = extra,
                    decimal = false,
                    onValueChange = {
                        extra = it
                        it.toIntOrNull()?.let { v -> commit { s -> s.copy(defaultExtraShoppingMinutes = v) } }
                    },
                )
                ToggleRow(
                    label = "Round-trip miles by default (Spark × 2)",
                    on = settings.defaultRoundTrip,
                ) { commit { it.copy(defaultRoundTrip = !it.defaultRoundTrip) } }
            }
        }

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

        // Auto-capture (accessibility-driven offer scraper).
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
                ToggleRow(
                    label = "Vibration cues per verdict",
                    on = settings.vibrationCues,
                ) { commit { it.copy(vibrationCues = !it.vibrationCues) } }
                ToggleRow(
                    label = "Show \"watching\" status notification",
                    on = settings.watchingPip,
                ) { commit { it.copy(watchingPip = !it.watchingPip) } }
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

        // Background alerts (notification-listener-driven).
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Background offer alerts", style = MaterialTheme.typography.titleMedium)
                Text(
                    "When Spark is in the background and an offer arrives, this watches " +
                        "Spark's own \"You have offers to preview\" notification and either " +
                        "nudges you, or auto-opens Spark so the verdict can show. Requires " +
                        "Notification access — separate from Accessibility.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToggleRow(
                    label = "Enable background alerts",
                    on = settings.backgroundAlertsEnabled,
                ) { commit { it.copy(backgroundAlertsEnabled = !it.backgroundAlertsEnabled) } }
                if (settings.backgroundAlertsEnabled) {
                    ToggleRow(
                        label = "Auto-open Spark when an offer arrives",
                        on = settings.autoOpenSpark,
                    ) { commit { it.copy(autoOpenSpark = !it.autoOpenSpark) } }
                    Text(
                        if (settings.autoOpenSpark)
                            "Spark Decision will yank Spark into the foreground when its " +
                                "offer alert fires — except for a 60-second grace period " +
                                "right after you intentionally leave Spark."
                        else
                            "You'll get a high-priority notification instead. Tap it to " +
                                "switch to Spark; the verdict appears automatically.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { ctx.startActivity(intent) }
                    },
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Open notification access settings") }
            }
        }

        // Auto-accept (rides on the same accessibility service).
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Auto-accept", style = MaterialTheme.typography.titleMedium)
                Text(
                    "When an offer scores ACCEPT and only one offer is on screen, Spark " +
                        "Decision will tap Spark's Accept button for you. Disarms after " +
                        "one acceptance unless you turn off one-shot mode.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToggleRow(
                    label = "Enable auto-accept",
                    on = settings.autoAcceptEnabled,
                ) { commit { it.copy(autoAcceptEnabled = !it.autoAcceptEnabled) } }
                if (settings.autoAcceptEnabled) {
                    ToggleRow(
                        label = "One-shot (auto-disable after one acceptance)",
                        on = settings.autoAcceptOneShot,
                    ) { commit { it.copy(autoAcceptOneShot = !it.autoAcceptOneShot) } }
                }
                ToggleRow(
                    label = "Auto-start Trip when I tap Accept in Spark",
                    on = settings.autoStartTripOnAccept,
                ) { commit { it.copy(autoStartTripOnAccept = !it.autoStartTripOnAccept) } }
                Text(
                    "Auto-accept only fires on single-offer screens. Multi-offer screens " +
                        "always require your finger.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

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
                    androidx.compose.material3.Surface(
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
            }
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Restore defaults",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "Resets cost assumptions to gas \$4.75 / 26 mpg / \$0.725 per mile.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { showRestoreDialog = true }) {
                    Text("Restore")
                }
            }
        }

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
                Text(
                    "Version $versionName (build $versionCode)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Package: ${ctx.packageName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Where your data lives",
                    style = MaterialTheme.typography.titleSmall,
                )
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
                    "This will reset gas price, MPG, vehicle cost, default extra minutes, and " +
                        "round-trip mode back to defaults. Your trip history is not affected."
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
