package com.sparkdecision.app.ui.single

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sparkdecision.app.ocr.OfferOcr
import kotlinx.coroutines.launch
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Calibration
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.allocationFor
import com.sparkdecision.app.domain.metrics
import com.sparkdecision.app.domain.scoreSingle
import com.sparkdecision.app.domain.validity
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.components.AllocationBlock
import com.sparkdecision.app.ui.components.DecisionPill
import com.sparkdecision.app.ui.components.LabeledNumberField
import com.sparkdecision.app.ui.components.MetricLabelValue
import com.sparkdecision.app.ui.components.ToggleRow
import com.sparkdecision.app.ui.theme.decisionColors

@Composable
fun SingleOfferScreen(
    onStartTrip: (ActiveTrip) -> Unit,
    contentPadding: PaddingValues,
) {
    val ctx = LocalContext.current
    val settings by SettingsStore.get(ctx).state.collectAsStateWithLifecycle()
    val rawCalibration by CalibrationStore.state.collectAsStateWithLifecycle()
    val calibration = if (settings.useLearnedCalibration) rawCalibration else Calibration.NONE

    var pay by remember { mutableStateOf("17") }
    var stops by remember { mutableStateOf("2") }
    var sparkMiles by remember { mutableStateOf("5.6") }
    var sparkMinutes by remember { mutableStateOf("16") }
    var extraMinutes by remember(settings) { mutableStateOf(settings.defaultExtraShoppingMinutes.toString()) }

    var roundTrip by remember(settings) { mutableStateOf(settings.defaultRoundTrip) }
    var shopping by remember { mutableStateOf(true) }
    var apartment by remember { mutableStateOf(false) }
    var heavy by remember { mutableStateOf(false) }
    var badWeather by remember { mutableStateOf(false) }

    var ocrBusy by remember { mutableStateOf(false) }
    var ocrError by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ocrError = null
        ocrBusy = true
        coroutineScope.launch {
            try {
                val parsed = OfferOcr.extractFromImage(ctx, uri)
                val first = parsed.firstOrNull { it.pay != null && it.pay > 0.0 }
                    ?: parsed.firstOrNull()
                if (first == null) {
                    ocrError = "Couldn't find offer text in that screenshot."
                } else {
                    first.pay?.let { pay = "%.2f".format(it).trimEnd('0').trimEnd('.') }
                    first.stops?.let { stops = it.toString() }
                    first.miles?.let { sparkMiles = "%.1f".format(it) }
                    first.minutes?.let { sparkMinutes = it.toString() }
                    first.orderType?.let { type ->
                        if (type.contains("Shopping", ignoreCase = true)) shopping = true
                    }
                    if (first.rawText.contains("Apartment", ignoreCase = true)) apartment = true
                }
            } catch (t: Throwable) {
                ocrError = "OCR failed: ${t.message ?: t::class.java.simpleName}"
            } finally {
                ocrBusy = false
            }
        }
    }

    val input = OfferInput(
        pay = pay.toDoubleOrNull() ?: 0.0,
        stops = stops.toIntOrNull() ?: 1,
        sparkMiles = sparkMiles.toDoubleOrNull() ?: 0.0,
        sparkMinutes = sparkMinutes.toIntOrNull() ?: 0,
        extraMinutes = extraMinutes.toIntOrNull() ?: 0,
        orderType = if (shopping) "Shopping" else "",
        shopping = shopping,
        heavy = heavy,
        apartment = apartment,
        badWeather = badWeather,
        roundTrip = roundTrip,
    )
    val metrics = input.metrics(settings, calibration)
    val result = scoreSingle(input, metrics)
    val isValid = input.validity().isValid
    val allocation = allocationFor(metrics, settings)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Single Offer", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Type what the Spark offer card shows, or import a screenshot to autofill.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = { pickImage.launch("image/*") },
                enabled = !ocrBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (ocrBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("Reading screenshot...")
                } else {
                    Icon(Icons.Outlined.Image, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Import screenshot")
                }
            }
        }
        ocrError?.let { err ->
            Text(
                err,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        // Decision card up top — it's the answer the user came here for.
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row {
                    DecisionPill(result.decision)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Score ${result.score}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    Format.money(input.pay),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${"%.1f".format(input.sparkMiles)} mi · ${input.sparkMinutes} min · ${Format.stops(input.stops)}  →  " +
                        "real ${"%.1f".format(metrics.realMiles)} mi · ${metrics.totalMinutes} min",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (input.extraMinutes > 0) {
                    Text(
                        "Includes +${input.extraMinutes} min shopping/wait",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    result.reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue("$ / mile", Format.moneyOrDash(metrics.payPerMile, isValid), Modifier.weight(1f))
                    MetricLabelValue("$ / hour", Format.rateOrDash(metrics.payPerHour, isValid), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue("Cash after gas", Format.moneyOrDash(metrics.cashAfterGas, isValid), Modifier.weight(1f))
                    MetricLabelValue("Profit after vehicle cost", Format.moneyOrDash(metrics.conservativeProfit, isValid), Modifier.weight(1f))
                }

                if (isValid) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AllocationBlock(allocation = allocation)
                }

                Button(
                    onClick = {
                        onStartTrip(
                            ActiveTrip(
                                pay = input.pay,
                                shownMiles = input.sparkMiles,
                                shownMinutes = input.sparkMinutes,
                                stops = input.stops,
                                orderType = if (shopping) "Shopping" else "Delivery",
                                decisionScore = result.score,
                                startTimestamp = System.currentTimeMillis(),
                                odometerStart = null,
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    enabled = isValid && result.decision != Decision.REJECT,
                ) {
                    Icon(Icons.Outlined.PlayArrow, null)
                    Spacer(Modifier.size(8.dp))
                    Text(
                        when {
                            !isValid -> "Fix missing fields"
                            result.decision == Decision.REJECT -> "Start anyway"
                            else -> "Start Trip"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Offer details", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledNumberField("Pay ($)", pay, { pay = it }, Modifier.weight(1f))
                    LabeledNumberField("Stops", stops, { stops = it }, Modifier.weight(1f), decimal = false)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledNumberField("Spark miles", sparkMiles, { sparkMiles = it }, Modifier.weight(1f))
                    LabeledNumberField("Spark minutes", sparkMinutes, { sparkMinutes = it }, Modifier.weight(1f), decimal = false)
                }
                LabeledNumberField("Extra pickup/shopping/wait min", extraMinutes, { extraMinutes = it }, decimal = false)
                Text(
                    "For shopping orders, add 10–30 min — Spark's shown minutes can be optimistic.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Conditions", style = MaterialTheme.typography.titleMedium)
                ToggleRow("Round-trip miles (Spark × 2)", roundTrip) { roundTrip = !roundTrip }
                ToggleRow("Shopping order", shopping) { shopping = !shopping }
                ToggleRow("Apartment / stairs / confusing drop-off", apartment) { apartment = !apartment }
                ToggleRow("Heavy or many items", heavy) { heavy = !heavy }
                ToggleRow("Bad weather / night / unsafe area", badWeather) { badWeather = !badWeather }
            }
        }

        if (result.notes.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Why", style = MaterialTheme.typography.titleMedium)
                    result.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }

        Text(
            "Assumptions: gas \$${"%.2f".format(settings.gasPricePerGallon)}/gal · " +
                "${"%.0f".format(settings.mpg)} mpg · " +
                "vehicle \$${"%.3f".format(settings.vehicleCostPerMile)}/mile. " +
                "Change in Settings.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
    }
}
