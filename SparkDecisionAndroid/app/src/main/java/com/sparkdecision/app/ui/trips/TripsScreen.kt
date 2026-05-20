package com.sparkdecision.app.ui.trips

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.HistoryToggleOff
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.sparkdecision.app.data.Insights
import com.sparkdecision.app.data.MoneySplitStats
import com.sparkdecision.app.data.OrderTypeRanking
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.data.StatsPeriod
import com.sparkdecision.app.data.Trip
import com.sparkdecision.app.data.TripStats
import com.sparkdecision.app.domain.Allocation
import com.sparkdecision.app.ui.components.AllocationBlock
import com.sparkdecision.app.export.CsvExporter
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.components.LabeledNumberField
import com.sparkdecision.app.ui.components.LabeledTextField
import com.sparkdecision.app.ui.components.MetricLabelValue
import com.sparkdecision.app.ui.components.ToggleRow
import com.sparkdecision.app.ui.theme.decisionColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TripsScreen(
    contentPadding: PaddingValues,
    viewModel: TripsViewModel = viewModel(),
) {
    val active by viewModel.active.collectAsStateWithLifecycle()
    val trips by viewModel.trips.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val insights by viewModel.insights.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    var showEndDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf(StatsPeriod.Day) }
    val moneySplit by viewModel.moneySplitFor(period).collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Text("Trips", style = MaterialTheme.typography.headlineMedium) }

        item {
            if (active != null) {
                ActiveTripCard(
                    onSetOdometerStart = viewModel::setOdometerStart,
                    onCancel = viewModel::cancelActive,
                    onEnd = { showEndDialog = true },
                    activeOrderType = active!!.orderType,
                    activePay = active!!.pay,
                    activeStartTs = active!!.startTimestamp,
                    odoStart = active!!.odometerStart,
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "No active trip. Tap a verdict notification to start a trip — " +
                                "or use Add completed trip below to enter one after the fact.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = { showAddDialog = true },
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Outlined.Add, null)
                            Spacer(Modifier.size(6.dp))
                            Text("Add completed trip")
                        }
                    }
                }
            }
        }

        item { MoneySplitCard(period = period, onPeriodChange = { period = it }, stats = moneySplit) }
        item { InsightsCard(insights = insights, tripCount = trips.size) }
        item { StatsCard(stats) }

        item {
            var importToast by remember { mutableStateOf<String?>(null) }
            val importScope = rememberCoroutineScope()
            val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                importScope.launch {
                    runCatching {
                        val added = withContext(kotlinx.coroutines.Dispatchers.IO) {
                            viewModel.importBackup(uri)
                        }
                        importToast = "Imported $added new trip${if (added == 1) "" else "s"}."
                    }.onFailure {
                        importToast = "Import failed: ${it.message ?: it::class.java.simpleName}"
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (trips.isNotEmpty()) {
                                val s = SettingsStore.get(ctx).current()
                                val intent = CsvExporter.writeAndShare(ctx, trips, s.gasPricePerGallon, s.mpg, s.vehicleCostPerMile)
                                ctx.startActivity(Intent.createChooser(intent, "Export trips CSV"))
                            }
                        },
                        enabled = trips.isNotEmpty(),
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Outlined.FileDownload, null)
                        Spacer(Modifier.size(6.dp))
                        Text("Export CSV")
                    }
                    OutlinedButton(
                        onClick = { shareMoneySplitSummary(ctx, moneySplit) },
                        enabled = moneySplit.completedTrips > 0,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Share summary")
                    }
                }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("text/*", "text/csv", "text/comma-separated-values", "*/*")) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Import trips from backup CSV") }
                // v3.19: destructive wipe. Behind a confirm dialog so a stray tap doesn't
                // nuke months of data. Backup CSVs in Downloads/ are untouched so this is
                // recoverable via Import if the user changes their mind.
                OutlinedButton(
                    onClick = { showClearAllDialog = true },
                    enabled = trips.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, null)
                    Spacer(Modifier.size(6.dp))
                    Text("Clear all trips")
                }
                Text(
                    "Tip: every saved trip auto-backs up to your phone's Downloads folder as " +
                        "spark-decision-trips-<date>.csv. Pick that file here after a reinstall " +
                        "to restore the records.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                importToast?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        item {
            Text(
                "History · ${trips.size}",
                style = MaterialTheme.typography.titleMedium,
            )
        }

        items(trips, key = { it.id }) { trip ->
            TripRow(trip, onDelete = { viewModel.deleteTrip(trip) })
        }

        if (trips.isEmpty()) {
            item { EmptyTripsState() }
        }

        item { Spacer(Modifier.height(40.dp)) }
    }

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllTrips()
                        showClearAllDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("Delete all") }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) { Text("Cancel") }
            },
            title = { Text("Clear all trips?") },
            text = {
                Text(
                    "This will permanently remove ${trips.size} trip${if (trips.size == 1) "" else "s"} " +
                        "from the database. Captures are not affected. Backup CSVs already in your " +
                        "Downloads folder stay there — you can re-import them later if you change " +
                        "your mind. Calibration will retrain from any new trips you log going forward.",
                )
            },
        )
    }

    if (showEndDialog && active != null) {
        EndTripDialog(
            startTs = active!!.startTimestamp,
            odoStart = active!!.odometerStart,
            initialGasPrice = SettingsStore.get(ctx).current().gasPricePerGallon,
            onDismiss = { showEndDialog = false },
            onConfirm = { odoEnd, gas, worth, notes ->
                viewModel.endTrip(odoEnd, gas, worth, notes)
                showEndDialog = false
            },
        )
    }

    if (showAddDialog) {
        AddCompletedTripDialog(
            initialGasPrice = SettingsStore.get(ctx).current().gasPricePerGallon,
            onDismiss = { showAddDialog = false },
            onConfirm = { pay, miles, mins, gas, orderType, worth, notes ->
                viewModel.addManualTrip(pay, miles, mins, gas, orderType, worth, notes)
                showAddDialog = false
            },
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MoneySplitCard(
    period: StatsPeriod,
    onPeriodChange: (StatsPeriod) -> Unit,
    stats: MoneySplitStats,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Money split", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text(
                    "${stats.completedTrips} ${if (stats.completedTrips == 1) "trip" else "trips"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                StatsPeriod.values().forEachIndexed { i, p ->
                    SegmentedButton(
                        selected = period == p,
                        onClick = { onPeriodChange(p) },
                        shape = SegmentedButtonDefaults.itemShape(i, StatsPeriod.values().size),
                    ) { Text(p.label) }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MetricLabelValue("Gross pay", Format.money(stats.grossPay), Modifier.weight(1f))
                MetricLabelValue("Actual miles", "%.1f mi".format(stats.actualMiles), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MetricLabelValue("Active time", formatActive(stats.activeMinutes), Modifier.weight(1f))
                MetricLabelValue("Trips", stats.completedTrips.toString(), Modifier.weight(1f))
            }

            // The allocation block does the heavy lifting — bar + per-bucket lines including
            // tax reserve when it's enabled.
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AllocationBlock(
                allocation = Allocation(
                    grossPay = stats.grossPay,
                    gasReserve = stats.gasReserve,
                    carReserve = stats.carReserve,
                    taxReserve = stats.taxReserve,
                    safeToSpendProfit = stats.safeToSpend,
                ),
            )
        }
    }
}

@Composable
private fun InsightsCard(insights: Insights?, tripCount: Int) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Insights", style = MaterialTheme.typography.titleMedium)
            if (insights == null) {
                val remaining = (10 - tripCount).coerceAtLeast(0)
                Text(
                    if (remaining > 0) "Log $remaining more ${if (remaining == 1) "trip" else "trips"} to unlock insights."
                    else "Log 10 trips to unlock insights.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue(
                        "Avg miles multiplier",
                        "×%.2f".format(insights.averageMilesMultiplier),
                        Modifier.weight(1f),
                    )
                    MetricLabelValue(
                        "Avg extra minutes",
                        "%.0f min".format(insights.averageExtraMinutes),
                        Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue(
                        "Avg profit after vehicle cost",
                        Format.money(insights.averageProfitAfterVehicleCost),
                        Modifier.weight(1f),
                    )
                    MetricLabelValue(
                        "Avg safe-to-spend / hour",
                        Format.rate(insights.averageSafeToSpendPerHour),
                        Modifier.weight(1f),
                    )
                }
                insights.bestOrderType?.let { OrderTypeLine(prefix = "Best", ranking = it, positive = true) }
                insights.worstOrderType?.let { OrderTypeLine(prefix = "Worst", ranking = it, positive = false) }
            }
        }
    }
}

@Composable
private fun OrderTypeLine(prefix: String, ranking: OrderTypeRanking, positive: Boolean) {
    Text(
        "$prefix order type: ${ranking.orderType} · ${Format.rate(ranking.avgSafeToSpendPerHour)} safe/hr · ${ranking.tripCount} trips",
        style = MaterialTheme.typography.bodyMedium,
        color = if (positive) com.sparkdecision.app.ui.theme.decisionColors().onAccept
                else com.sparkdecision.app.ui.theme.decisionColors().onReject,
    )
}

private fun formatActive(min: Int): String {
    if (min < 60) return "$min min"
    val h = min / 60
    val m = min % 60
    return if (m == 0) "${h} hr" else "${h}h ${m}m"
}

@Composable
private fun ActiveTripCard(
    activeOrderType: String,
    activePay: Double,
    activeStartTs: Long,
    odoStart: Double?,
    onSetOdometerStart: (Double?) -> Unit,
    onCancel: () -> Unit,
    onEnd: () -> Unit,
) {
    var elapsedMs by remember { mutableStateOf(System.currentTimeMillis() - activeStartTs) }
    LaunchedEffect(activeStartTs) {
        while (true) {
            elapsedMs = System.currentTimeMillis() - activeStartTs
            delay(1000)
        }
    }

    var odoText by remember { mutableStateOf(odoStart?.let { "%.1f".format(it) }.orEmpty()) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ACTIVE TRIP", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                Text(formatElapsed(elapsedMs), style = MaterialTheme.typography.titleLarge)
            }
            Text(
                "${activeOrderType.ifBlank { "Delivery" }} · ${Format.money(activePay)}",
                style = MaterialTheme.typography.titleMedium,
            )

            LabeledNumberField(
                label = "Odometer start (optional)",
                value = odoText,
                onValueChange = {
                    odoText = it
                    onSetOdometerStart(it.toDoubleOrNull())
                },
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Cancel") }
                Button(
                    onClick = onEnd,
                    modifier = Modifier.weight(2f).height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Outlined.Stop, null)
                    Spacer(Modifier.size(6.dp))
                    Text("End Trip")
                }
            }
        }
    }
}

@Composable
private fun StatsCard(stats: TripStats) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Averages · ${stats.count} trips", style = MaterialTheme.typography.titleMedium)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MetricLabelValue("Avg pay/hour", Format.rate(stats.avgPayPerHour), Modifier.weight(1f))
                MetricLabelValue("Avg pay/mile", Format.money(stats.avgPayPerMile), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MetricLabelValue("Avg actual miles", "%.1f mi".format(stats.avgActualMiles), Modifier.weight(1f))
                MetricLabelValue("Avg actual minutes", "%.0f min".format(stats.avgActualMinutes), Modifier.weight(1f))
            }
            MetricLabelValue("Avg profit after vehicle cost", Format.money(stats.avgConservativeProfit))
        }
    }
}

@Composable
private fun TripRow(trip: Trip, onDelete: () -> Unit) {
    val df = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }
    val c = decisionColors()
    val (worthBg, worthFg) = if (trip.worthIt) c.acceptBg to c.onAccept else c.rejectBg to c.onReject

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(df.format(Date(trip.startTimestamp)), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                Surface(
                    color = worthBg,
                    contentColor = worthFg,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        if (trip.worthIt) "Worth it" else "Not worth it",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete")
                }
            }
            Text(
                "${trip.orderType.ifBlank { "Delivery" }} · ${Format.money(trip.pay)}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            val miles = trip.actualMiles?.let { "%.1f mi".format(it) } ?: "— mi"
            Text(
                "${trip.actualMinutes} min · $miles · ${Format.rate(trip.payPerHour)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Spark showed: ${"%.1f".format(trip.shownMiles)} mi / ${trip.shownMinutes} min · " +
                    Format.dropOffsFromStops(trip.stops),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (trip.notes.isNotBlank()) {
                Text(
                    "\"${trip.notes}\"",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun EndTripDialog(
    startTs: Long,
    odoStart: Double?,
    initialGasPrice: Double,
    onDismiss: () -> Unit,
    onConfirm: (odoEnd: Double, gasPrice: Double, worthIt: Boolean, notes: String) -> Unit,
) {
    var odoEnd by remember { mutableStateOf("") }
    var gasPrice by remember { mutableStateOf("%.2f".format(initialGasPrice)) }
    var worth by remember { mutableStateOf(true) }
    var notes by remember { mutableStateOf("") }
    var odoError by remember { mutableStateOf<String?>(null) }

    val elapsedMin = ((System.currentTimeMillis() - startTs) / 60000L).toInt()

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            // v3.19: end odometer required for ALL end-trip paths so calibration trains on
            // complete data. Validate inline before invoking onConfirm with a non-null Double.
            Button(onClick = {
                val v = odoEnd.toDoubleOrNull()
                when {
                    v == null -> odoError = "Ending odometer is required."
                    odoStart != null && v < odoStart ->
                        odoError = "End can't be less than start (${"%.1f".format(odoStart)})."
                    else -> onConfirm(v, gasPrice.toDoubleOrNull() ?: initialGasPrice, worth, notes)
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("End Trip") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("$elapsedMin actual minutes", style = MaterialTheme.typography.titleMedium)
                LabeledNumberField(
                    label = if (odoStart != null) "Odometer end (start was ${"%.1f".format(odoStart)})"
                            else "Odometer end (required)",
                    value = odoEnd,
                    onValueChange = { odoEnd = it; odoError = null },
                )
                odoError?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                LabeledNumberField(
                    label = "Gas price ($/gal)",
                    value = gasPrice,
                    onValueChange = { gasPrice = it },
                )
                ToggleRow("Worth it?", worth) { worth = !worth }
                LabeledTextField(
                    label = "Notes",
                    value = notes,
                    onValueChange = { notes = it },
                    placeholder = "Anything to remember about this trip",
                    singleLine = false,
                )
            }
        },
    )
}

@Composable
private fun EmptyTripsState() {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Outlined.HistoryToggleOff,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
            )
            Text(
                "No trips logged yet",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "Start a trip from an accepted offer. Completed trips will appear here with averages and CSV export.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun AddCompletedTripDialog(
    initialGasPrice: Double,
    onDismiss: () -> Unit,
    onConfirm: (
        pay: Double,
        actualMiles: Double?,
        actualMinutes: Int,
        gasPrice: Double,
        orderType: String,
        worthIt: Boolean,
        notes: String,
    ) -> Unit,
) {
    var pay by remember { mutableStateOf("") }
    var miles by remember { mutableStateOf("") }
    var mins by remember { mutableStateOf("") }
    var gasPrice by remember { mutableStateOf("%.2f".format(initialGasPrice)) }
    var orderType by remember { mutableStateOf("Delivery") }
    var worth by remember { mutableStateOf(true) }
    var notes by remember { mutableStateOf("") }

    val canSave = (pay.toDoubleOrNull() ?: 0.0) > 0 && (mins.toIntOrNull() ?: 0) > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        pay.toDoubleOrNull() ?: 0.0,
                        miles.toDoubleOrNull(),
                        mins.toIntOrNull() ?: 0,
                        gasPrice.toDoubleOrNull() ?: initialGasPrice,
                        orderType.ifBlank { "Delivery" },
                        worth,
                        notes,
                    )
                },
                enabled = canSave,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Add completed trip") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledNumberField("Pay ($)", pay, { pay = it }, Modifier.weight(1f))
                    LabeledNumberField("Actual miles", miles, { miles = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledNumberField("Actual minutes", mins, { mins = it }, Modifier.weight(1f), decimal = false)
                    LabeledNumberField("Gas price ($/gal)", gasPrice, { gasPrice = it }, Modifier.weight(1f))
                }
                LabeledTextField("Order type", orderType, { orderType = it }, placeholder = "Delivery / Shopping / …")
                ToggleRow("Worth it?", worth) { worth = !worth }
                LabeledTextField("Notes", notes, { notes = it }, placeholder = "Anything to remember", singleLine = false)
            }
        },
    )
}

private fun formatElapsed(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

/**
 * Build a one-paragraph plain-text summary of the current period's money split and open the
 * share sheet. Friends-feedback friendly: paste into chat, email, anywhere. v3.10 may add a
 * rendered card image for visual sharing; for v3.9 the text version covers the common case.
 */
private fun shareMoneySplitSummary(ctx: android.content.Context, stats: MoneySplitStats) {
    val hours = stats.activeMinutes / 60.0
    val perHour = if (hours > 0) stats.grossPay / hours else 0.0
    val perMile = if (stats.actualMiles > 0) stats.grossPay / stats.actualMiles else 0.0
    val body = buildString {
        appendLine("Spark Decision — ${stats.period.label}")
        appendLine("${stats.completedTrips} trip${if (stats.completedTrips == 1) "" else "s"} · ${"%.1f".format(stats.actualMiles)} mi · ${stats.activeMinutes} min active")
        appendLine("Earned: $${"%.2f".format(stats.grossPay)} · \$${"%.2f".format(perMile)}/mi · \$${"%.2f".format(perHour)}/hr")
        appendLine("Gas reserve: $${"%.2f".format(stats.gasReserve)}")
        appendLine("Car reserve: $${"%.2f".format(stats.carReserve)}")
        if (stats.taxReserve > 0.0) appendLine("Tax reserve: $${"%.2f".format(stats.taxReserve)}")
        appendLine("Safe to spend: $${"%.2f".format(stats.safeToSpend)}")
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Spark Decision — ${stats.period.label}")
        putExtra(Intent.EXTRA_TEXT, body)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(intent, "Share summary").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { ctx.startActivity(chooser) }
}
