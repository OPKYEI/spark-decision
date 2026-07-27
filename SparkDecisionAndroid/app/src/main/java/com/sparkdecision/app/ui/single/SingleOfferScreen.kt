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
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.AreaCoords
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.data.ReturnDistanceResolver
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Calibration
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.allocationFor
import com.sparkdecision.app.domain.metrics
import com.sparkdecision.app.domain.scoreOffer
import com.sparkdecision.app.domain.validity
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.components.AllocationBlock
import com.sparkdecision.app.ui.components.DecisionPill
import com.sparkdecision.app.ui.components.DestinationAreaDropdown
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

    // v3.8: defaults emptied. Earlier defaults of $17 / 5.6mi / 16min / 2 stops produced a
    // visible verdict on first render that the user could mistake for a real offer — and
    // worse, the Start Trip button was enabled and would commit those bogus numbers to the
    // trip log. Empty values + the existing validity gate keep Start disabled until the user
    // actually fills the fields in.
    var pay by remember { mutableStateOf("") }
    var stops by remember { mutableStateOf("") }
    var sparkMiles by remember { mutableStateOf("") }
    var sparkMinutes by remember { mutableStateOf("") }
    var extraMinutes by remember(settings) { mutableStateOf(settings.defaultExtraShoppingMinutes.toString()) }

    var roundTrip by remember(settings) { mutableStateOf(settings.defaultRoundTrip) }
    var shopping by remember { mutableStateOf(true) }
    var apartment by remember { mutableStateOf(false) }
    var lightPackages by remember { mutableStateOf(false) }

    // v4.1 Section D3: optional destination area → resolved return leg (cache/geocode)
    // instead of the settings default guess.
    var destinationArea by remember { mutableStateOf("") }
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

    // v3.7: screenshot import removed. Auto-capture from the live verdict notification
    // covers the common case; manual entry below covers everything else.

    val input = OfferInput(
        pay = pay.toDoubleOrNull() ?: 0.0,
        stops = stops.toIntOrNull() ?: 1,
        sparkMiles = sparkMiles.toDoubleOrNull() ?: 0.0,
        sparkMinutes = sparkMinutes.toIntOrNull() ?: 0,
        extraMinutes = extraMinutes.toIntOrNull() ?: 0,
        orderType = if (shopping) "Shopping" else "",
        apartment = apartment,
        roundTrip = roundTrip,
        resolvedReturnMiles = resolvedReturn?.miles,
        resolvedReturnSource = resolvedReturn?.source ?: "default",
        lightPackages = lightPackages,
    )
    val metrics = input.metrics(settings, calibration)
    val result = scoreOffer(input, metrics, settings)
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
            "Type what the Spark offer card shows. Auto-capture from notifications handles " +
                "most cases — this screen is for manual checks.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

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
                    "${"%.1f".format(input.sparkMiles)} mi · ${input.sparkMinutes} min · ${Format.dropOffsFromStops(input.stops)}  →  " +
                        "real ${"%.1f".format(metrics.realMiles)} mi incl. " +
                        "~${"%.0f".format(metrics.returnMiles)} mi back " +
                        "(${if (metrics.returnSource == "default") "est." else metrics.returnSource}) · " +
                        "~${metrics.estimatedMinutes} min real",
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
                // gasOnlyMode: gas-only profit/hr leads; full-cost shown as secondary.
                if (settings.gasOnlyMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MetricLabelValue("Profit / hr (gas only)", Format.rateOrDash(metrics.profitPerHourGasOnly, isValid), Modifier.weight(1f))
                        MetricLabelValue("Profit after gas", Format.moneyOrDash(metrics.cashAfterGas, isValid), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MetricLabelValue("Full-cost profit / hr", Format.rateOrDash(metrics.profitPerHour, isValid), Modifier.weight(1f))
                        MetricLabelValue("Profit after car costs", Format.moneyOrDash(metrics.conservativeProfit, isValid), Modifier.weight(1f))
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MetricLabelValue("Profit / hr (after car costs)", Format.rateOrDash(metrics.profitPerHour, isValid), Modifier.weight(1f))
                        MetricLabelValue("Profit after car costs", Format.moneyOrDash(metrics.conservativeProfit, isValid), Modifier.weight(1f))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue("Gross / hr (before costs)", Format.rateOrDash(metrics.payPerHour, isValid), Modifier.weight(1f))
                    MetricLabelValue("$ / mile", Format.moneyOrDash(metrics.payPerMile, isValid), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue("Cash after gas", Format.moneyOrDash(metrics.cashAfterGas, isValid), Modifier.weight(1f))
                    MetricLabelValue(
                        "Return leg",
                        if (isValid) "~${"%.0f".format(metrics.returnMiles)} mi " +
                            (if (metrics.returnSource == "default") "(est.)" else "(${metrics.returnSource})")
                        else "--",
                        Modifier.weight(1f),
                    )
                }
                if (isValid && metrics.returnSource == "default") {
                    Text(
                        "\$%.0f–%.0f/hr profit depending on return leg".format(
                            minOf(metrics.profitPerHourWorst, metrics.profitPerHourBest),
                            maxOf(metrics.profitPerHourWorst, metrics.profitPerHourBest),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                                destinationArea = destinationArea.ifBlank { null },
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
                    LabeledNumberField("Stops (Spark's count)", stops, { stops = it }, Modifier.weight(1f), decimal = false)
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
                ToggleRow("Light packages (quick handoffs — halves drop-off time & penalty)", lightPackages) { lightPackages = !lightPackages }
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
