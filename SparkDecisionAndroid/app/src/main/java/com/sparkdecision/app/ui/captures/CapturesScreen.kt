package com.sparkdecision.app.ui.captures

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
) {
    val captures by viewModel.captures.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val settings by SettingsStore.get(ctx).state.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
                        "Recent",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { shareCaptures(ctx, captures) },
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Share") }
                    OutlinedButton(
                        onClick = viewModel::clearAll,
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Clear all") }
                }
            }
        }

        items(captures, key = { it.id }) { offer ->
            CapturedOfferRow(offer = offer, onDelete = { viewModel.delete(offer) })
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
        }

        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun CapturedOfferRow(offer: CapturedOffer, onDelete: () -> Unit) {
    val df = remember { SimpleDateFormat("MMM d, h:mm:ss a", Locale.US) }
    val decision = runCatching { Decision.valueOf(offer.decisionRaw) }
        .getOrDefault(Decision.NEEDS_REVIEW)

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    df.format(Date(offer.capturedAt)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                DecisionPill(decision)
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete")
                }
            }
            Text(
                Format.money(offer.pay),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "${"%.1f".format(offer.sparkMiles)} mi · ${offer.sparkMinutes} min · " +
                    "${if (offer.stops == 1) "1 stop" else "${offer.stops} stops"}" +
                    if (offer.orderType.isNotBlank()) " · ${offer.orderType}" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MetricLabelValue("$ / mile", Format.money(offer.payPerMile), Modifier.weight(1f))
                MetricLabelValue("$ / hour", Format.rate(offer.payPerHour), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MetricLabelValue("Cash after gas", Format.money(offer.cashAfterGas), Modifier.weight(1f))
                MetricLabelValue("Profit after vehicle cost", Format.money(offer.profitAfterVehicleCost), Modifier.weight(1f))
            }
        }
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
 * Build a tab-separated text bundle of recent captures and open the system share sheet so the
 * user can send it via Phone Link / email / Drive. Preserves the same column shape a person
 * would expect to paste into a spreadsheet — date, decision, pay, miles, minutes, stops, type,
 * $/mi, $/hr, cash after gas, profit. No PII, just trip economics.
 */
private fun shareCaptures(context: android.content.Context, captures: List<CapturedOffer>) {
    val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    val header = listOf(
        "captured_at", "decision", "pay", "miles", "minutes", "stops", "type",
        "pay_per_mile", "pay_per_hour", "cash_after_gas", "profit_after_vehicle_cost",
    ).joinToString("\t")

    val rows = captures.joinToString("\n") { c ->
        listOf(
            df.format(Date(c.capturedAt)),
            c.decisionRaw,
            "%.2f".format(c.pay),
            "%.1f".format(c.sparkMiles),
            c.sparkMinutes.toString(),
            c.stops.toString(),
            c.orderType.ifBlank { "-" },
            "%.2f".format(c.payPerMile),
            "%.2f".format(c.payPerHour),
            "%.2f".format(c.cashAfterGas),
            "%.2f".format(c.profitAfterVehicleCost),
        ).joinToString("\t")
    }

    val capturedAt = df.format(Date())
    val body = buildString {
        appendLine("Spark Decision — captured offers")
        appendLine("Exported: $capturedAt")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
        appendLine("Rows: ${captures.size}")
        appendLine()
        appendLine(header)
        if (rows.isNotEmpty()) appendLine(rows)
    }

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Spark Decision captures $capturedAt")
        putExtra(Intent.EXTRA_TEXT, body)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(intent, "Share captures").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(chooser) }
}

