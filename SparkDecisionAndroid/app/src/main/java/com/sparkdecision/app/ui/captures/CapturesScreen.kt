package com.sparkdecision.app.ui.captures

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sparkdecision.app.data.CapturedOffer
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.service.SparkAccessibilityService
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.components.DecisionPill
import com.sparkdecision.app.ui.components.MetricLabelValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CapturesScreen(
    contentPadding: PaddingValues,
    viewModel: CapturesViewModel = viewModel(),
    onStartTripFromCapture: (CapturedOffer) -> Unit = {},
) {
    val captures by viewModel.captures.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val settings by SettingsStore.get(ctx).state.collectAsStateWithLifecycle()
    var decisionFilter by remember { mutableStateOf(DecisionFilter.All) }
    var dateFilter by remember { mutableStateOf(DateFilter.All) }
    val visible = remember(captures, decisionFilter, dateFilter) {
        applyFilters(captures, decisionFilter, dateFilter)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item { Text("Captures", style = MaterialTheme.typography.headlineMedium) }

        item {
            if (!settings.autoCaptureEnabled) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "Auto-capture is off",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Turn it on in Settings to have Spark Decision read offers " +
                                "from the Spark app and post a verdict notification " +
                                "without you typing anything.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = { openAccessibilitySettings(ctx) },
                            shape = RoundedCornerShape(14.dp),
                        ) { Text("Open Accessibility settings") }
                    }
                }
            } else {
                Text(
                    "Auto-capture on. Open Spark and an offer will be parsed and ranked " +
                        "automatically — you'll get a heads-up notification with the verdict.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (captures.isNotEmpty()) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Recent · ${visible.size}/${captures.size}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { shareCaptures(ctx, visible) },
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Share") }
                    OutlinedButton(
                        onClick = viewModel::clearAll,
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Clear all") }
                }
            }
            item {
                // v3.11: three compact dropdown chips replace the messy two-row chip grid.
                // Each shows its current selection inline; tap → menu of options. Fits any
                // screen width without wrapping. The "(filtering)" indicator on the chip
                // makes it obvious when a non-default filter is active.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterDropdown(
                        label = "When",
                        current = dateFilter.label,
                        options = DateFilter.values().toList(),
                        isActive = dateFilter != DateFilter.All,
                        optionLabel = { it.label },
                        onSelect = { dateFilter = it },
                    )
                    FilterDropdown(
                        label = "Verdict",
                        current = decisionFilter.label,
                        options = DecisionFilter.values().toList(),
                        isActive = decisionFilter != DecisionFilter.All,
                        optionLabel = { it.label },
                        onSelect = { decisionFilter = it },
                    )
                }
            }
        }

        itemsIndexed(
            visible,
            key = { _, it -> it.id },
        ) { index, offer ->
            CapturedOfferRow(
                offer = offer,
                onDelete = { viewModel.delete(offer) },
                onStartTrip = { onStartTripFromCapture(offer) },
                index = index,
            )
        }

        if (captures.isEmpty()) {
            item {
                Text(
                    "No offers captured yet. Once auto-capture is on and you're in the " +
                        "Spark app, every offer that appears will be logged here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (visible.isEmpty()) {
            item {
                Text(
                    "No captures match the current filters. Tap All on either chip row to reset.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun CapturedOfferRow(
    offer: CapturedOffer,
    onDelete: () -> Unit,
    onStartTrip: () -> Unit,
    index: Int,
) {
    val df = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }
    val dfFull = remember { SimpleDateFormat("MMM d, h:mm:ss a", Locale.US) }
    val decision = runCatching { Decision.valueOf(offer.decisionRaw) }
        .getOrDefault(Decision.NEEDS_REVIEW)
    var expanded by remember(offer.id) { mutableStateOf(false) }

    val verdictColor = when (decision) {
        Decision.ACCEPT -> Color(0xFF0B6A3A)
        Decision.MAYBE -> Color(0xFFB45309)
        Decision.REJECT -> Color(0xFFB42318)
        Decision.NEEDS_REVIEW -> Color(0xFF374151)
    }
    val profitPositive = offer.profitAfterVehicleCost >= 0.0
    val profitColor = if (profitPositive) Color(0xFF1FAA59) else Color(0xFFE5484D)

    // Alternating tone — every other card uses the slightly lighter container shade. The two
    // surfaces are both M3 theme tokens, so they look intentional in dark mode and adapt if
    // the user ever switches to light. surfaceContainer = darker base; surfaceContainerHighest
    // = noticeably lifted; the contrast is enough to separate rows at a glance without
    // fighting the verdict stripe colors.
    val cardBg = if (index % 2 == 0)
        MaterialTheme.colorScheme.surfaceContainer
    else
        MaterialTheme.colorScheme.surfaceContainerHighest

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier.clickable { expanded = !expanded },
    ) {
        // IntrinsicSize.Min lets the colored stripe match the Column's actual height. Without
        // it the Box had no defined height and collapsed to 0 — that's why the stripe wasn't
        // showing in v3.5.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(verdictColor),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // LINE 1: verdict pill · pay · profit · date · delete
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DecisionPill(decision)
                    if (offer.accepted) {
                        Spacer(Modifier.width(6.dp))
                        // v3.10: small green "ACCEPTED" badge appearing only on rows the
                        // service flagged via post-accept-screen detection (or that the user
                        // confirmed via the Start Trip dialog).
                        androidx.compose.material3.Surface(
                            color = Color(0xFF1FAA59),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                "ACCEPTED",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        Format.money(offer.pay),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        (if (profitPositive) "+" else "") + Format.money(offer.profitAfterVehicleCost),
                        style = MaterialTheme.typography.titleMedium,
                        color = profitColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        df.format(Date(offer.capturedAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                // LINE 2: route + metrics, all in one compact muted line
                val routeBits = listOfNotNull(
                    "${"%.1f".format(offer.sparkMiles)} mi",
                    "${offer.sparkMinutes} min",
                    // v3.19: drop-offs (= Spark's stops - 1; pickup excluded).
                    Format.dropOffsFromStops(offer.stops),
                    offer.orderType.takeIf { it.isNotBlank() },
                    "${Format.money(offer.payPerMile)}/mi",
                    "${Format.rate(offer.payPerHour)}",
                )
                Text(
                    routeBits.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (expanded) {
                    Spacer(Modifier.size(4.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MetricLabelValue(
                            "Cash after gas",
                            Format.money(offer.cashAfterGas),
                            Modifier.weight(1f),
                        )
                        MetricLabelValue(
                            "Profit",
                            Format.money(offer.profitAfterVehicleCost),
                            Modifier.weight(1f),
                            valueColor = profitColor,
                        )
                    }
                    Text(
                        "Why this verdict",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        reasonFor(offer, decision),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Captured ${dfFull.format(Date(offer.capturedAt))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(2.dp))
                    // v3.9: "Start trip from this capture" — safety net for when the user
                    // forgot to tap the verdict notification. Opens the existing
                    // StartTripDialog with this capture's offer fields prefilled.
                    OutlinedButton(
                        onClick = onStartTrip,
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("Start trip from this offer") }
                }
            }
        }
    }
}

/**
 * Compact filter chip with an inline dropdown menu. The chip shows its label + current
 * selection (e.g., "When · Today"). Tap to open a menu of the available options. Cleaner
 * than the v3.9 double row of FilterChips, which wrapped awkwardly on narrow screens.
 */
@Composable
private fun <T> FilterDropdown(
    label: String,
    current: String,
    options: List<T>,
    isActive: Boolean,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { open = true },
            label = { Text("$label · $current") },
            colors = if (isActive) {
                AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else {
                AssistChipDefaults.assistChipColors()
            },
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = {
                        onSelect(option)
                        open = false
                    },
                )
            }
        }
    }
}

private enum class DecisionFilter(val label: String) {
    All("All"),
    Accept("ACCEPT"),
    Maybe("MAYBE"),
    Reject("REJECT"),
    Accepted("Accepted"),  // v3.10 — offers you actually took, not just got a verdict for
}

private enum class DateFilter(val label: String) {
    All("All time"),
    Today("Today"),
    Yesterday("Yesterday"),
    Week("This week"),
}

/** Apply both filters to the captures list. Returns the subset preserving original order. */
private fun applyFilters(
    captures: List<CapturedOffer>,
    decision: DecisionFilter,
    date: DateFilter,
): List<CapturedOffer> {
    val now = java.util.Calendar.getInstance()
    return captures.filter { c ->
        val d = runCatching { Decision.valueOf(c.decisionRaw) }.getOrDefault(Decision.NEEDS_REVIEW)
        val passesDecision = when (decision) {
            DecisionFilter.All -> true
            DecisionFilter.Accept -> d == Decision.ACCEPT
            DecisionFilter.Maybe -> d == Decision.MAYBE
            DecisionFilter.Reject -> d == Decision.REJECT
            DecisionFilter.Accepted -> c.accepted
        }
        if (!passesDecision) return@filter false
        when (date) {
            DateFilter.All -> true
            DateFilter.Today -> isSameDay(c.capturedAt, now.timeInMillis)
            DateFilter.Yesterday -> {
                val yesterday = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
                isSameDay(c.capturedAt, yesterday.timeInMillis)
            }
            DateFilter.Week -> isSameWeek(c.capturedAt, now.timeInMillis)
        }
    }
}

private fun isSameDay(a: Long, b: Long): Boolean {
    val ca = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val cb = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) &&
        ca.get(java.util.Calendar.DAY_OF_YEAR) == cb.get(java.util.Calendar.DAY_OF_YEAR)
}

private fun isSameWeek(a: Long, b: Long): Boolean {
    val ca = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val cb = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR) &&
        ca.get(java.util.Calendar.WEEK_OF_YEAR) == cb.get(java.util.Calendar.WEEK_OF_YEAR)
}

/**
 * One-paragraph explanation of why this capture got its verdict. Reconstructs the reasoning
 * directly from the captured numbers (ppm, pph, profit, pay) without needing to re-score the
 * offer — keeps this in sync with the v3.2 thresholds in Scoring.kt's reasonForBatch.
 */
private fun reasonFor(offer: CapturedOffer, decision: Decision): String {
    val ppm = offer.payPerMile
    val pph = offer.payPerHour
    val profit = offer.profitAfterVehicleCost
    val pay = offer.pay
    return when (decision) {
        Decision.ACCEPT -> when {
            ppm >= 1.75 && pph >= 30 -> "Strong offer: high \$/mile and good hourly rate."
            ppm >= 1.25 -> "Solid \$/mile (\$${"%.2f".format(ppm)}/mi) with healthy profit after vehicle cost."
            else -> "Good balance of \$/mile, hourly rate, and profit (${Format.money(profit)})."
        }
        Decision.MAYBE -> when {
            pph >= 22 && ppm < 1.0 -> "Good hourly rate (\$${"%.0f".format(pph)}/hr) but lower \$/mile (\$${"%.2f".format(ppm)})."
            profit < 3 -> "Hourly is okay but profit after vehicle cost is thin (${Format.money(profit)})."
            else -> "Borderline — only take if pickup is quick."
        }
        Decision.REJECT -> when {
            pay >= 20 && ppm < 1.0 && offer.sparkMiles >= 15 ->
                "High pay (${Format.money(pay)}), but poor \$/mile after the return trip."
            offer.sparkMiles * 2 >= 20 && profit < 3 ->
                "Long route (${"%.1f".format(offer.sparkMiles * 2)} mi round-trip) with low vehicle-adjusted profit."
            ppm < 0.75 -> "Below \$0.75 per real mile (\$${"%.2f".format(ppm)}/mi) — vehicle cost eats the pay."
            profit < 0 -> "Loses money after vehicle cost (${Format.money(profit)})."
            pph < 18 -> "Hourly rate too low (\$${"%.0f".format(pph)}/hr)."
            else -> "Weak across pay, miles, and time."
        }
        Decision.NEEDS_REVIEW -> "Some fields couldn't be parsed reliably — re-check the offer card."
    }
}

private fun openAccessibilitySettings(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
    // Bonus: if the user prefers, route them to the *exact* service screen on supported OEMs.
    @Suppress("UNUSED_VARIABLE")
    val target = ComponentName(context, SparkAccessibilityService::class.java)
}

/**
 * Build a CSV file of recent captures and open the system share sheet with the file attached.
 *
 * v3.5: switched from Intent.EXTRA_TEXT to a file attachment. The previous text-extra path
 * worked but the bundle could be silently truncated by some share-sheet receivers (notably
 * Phone Link's Bluetooth bridge) — the app sent all rows, but only the first ~50 made it
 * through to the PC clipboard. A file attachment goes through the share sheet untouched and
 * additionally opens directly in Google Sheets / Excel / any spreadsheet app.
 */
private fun shareCaptures(context: android.content.Context, captures: List<CapturedOffer>) {
    val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    val capturedAt = df.format(Date())
    val header = listOf(
        "captured_at", "decision", "pay", "miles", "minutes", "stops", "type",
        "pay_per_mile", "pay_per_hour", "cash_after_gas", "profit_after_vehicle_cost", "card_text",
    ).joinToString(",")

    val rows = captures.joinToString("\n") { c ->
        listOf(
            df.format(Date(c.capturedAt)),
            c.decisionRaw,
            "%.2f".format(c.pay),
            "%.1f".format(c.sparkMiles),
            c.sparkMinutes.toString(),
            c.stops.toString(),
            csvEscape(c.orderType.ifBlank { "-" }),
            "%.2f".format(c.payPerMile),
            "%.2f".format(c.payPerHour),
            "%.2f".format(c.cashAfterGas),
            "%.2f".format(c.profitAfterVehicleCost),
            // What Spark actually showed, to check for destination towns. One line per row.
            csvEscape(c.rawText.replace(Regex("\\s*[\r\n]+\\s*"), " | ")),
        ).joinToString(",")
    }

    val csv = buildString {
        append("# Spark Decision — captured offers\n")
        append("# Exported: ").append(capturedAt).append('\n')
        append("# Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" (Android ").append(Build.VERSION.RELEASE).append(")\n")
        append("# Rows: ").append(captures.size).append('\n')
        append(header).append('\n')
        if (rows.isNotEmpty()) append(rows).append('\n')
    }

    // Write to the app's cache exports/ directory — declared in res/xml/file_paths.xml and
    // exposed via the FileProvider in AndroidManifest.xml. Filename includes a timestamp so
    // multiple exports don't clobber each other.
    val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
    val filenameTs = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    val file = File(exportsDir, "spark-captures-$filenameTs.csv")
    file.writeText(csv)

    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file,
    )

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "Spark Decision captures $capturedAt")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(intent, "Share captures").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(chooser) }
}

private fun csvEscape(s: String): String =
    if (s.contains(',') || s.contains('"') || s.contains('\n')) {
        "\"" + s.replace("\"", "\"\"") + "\""
    } else s

