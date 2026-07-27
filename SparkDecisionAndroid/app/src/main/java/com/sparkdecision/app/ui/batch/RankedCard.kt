package com.sparkdecision.app.ui.batch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sparkdecision.app.domain.Allocation
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.OcrStatus
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.OfferValidity
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.components.AllocationBlock
import com.sparkdecision.app.ui.components.DecisionPill
import com.sparkdecision.app.ui.components.MetricLabelValue
import com.sparkdecision.app.ui.theme.decisionColors

/**
 * Compact ranked offer card. Best valid card gets a 2dp primary border + BEST pill.
 * Invalid offers (NEEDS_REVIEW) suppress impossible metrics and offer a "Fix OCR" CTA instead
 * of Start Trip — we never want the user starting a trip on an OCR fragment.
 */
@Composable
fun RankedCard(
    rank: Int,
    isBest: Boolean,
    entry: OfferEntry,
    input: OfferInput,
    metrics: OfferMetrics,
    score: ScoreResult,
    validity: OfferValidity,
    ocrStatus: OcrStatus,
    allocation: Allocation,
    maxDropOffs: Int = 12,
    gasOnlyMode: Boolean = false,
    areaOptions: List<String> = emptyList(),
    onChange: (OfferEntry) -> Unit,
    onToggleEdit: () -> Unit,
    onStartTrip: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bestBorder = if (isBest)
        BorderStroke(2.dp, decisionColors().bestAccent) else null

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = bestBorder,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header row: rank + BEST badge — decision pill on the right.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (validity.isValid) "#$rank" else "—",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (isBest) {
                    Spacer(Modifier.padding(start = 8.dp))
                    BestBadge()
                }
                Spacer(Modifier.weight(1f))
                DecisionPill(score.decision)
            }

            // Headline pay
            val pay = entry.pay.toDoubleOrNull() ?: 0.0
            Text(
                if (pay > 0) Format.money(pay) else "--",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
            )

            // Route lines
            RouteLine(
                label = "Spark route",
                miles = entry.sparkMiles.toDoubleOrNull() ?: 0.0,
                minutes = entry.sparkMinutes.toIntOrNull() ?: 0,
                stops = entry.stops.toIntOrNull() ?: 0,
                showStops = true,
                isValid = "miles" !in validity.missing && "minutes" !in validity.missing,
            )
            if (validity.isValid) {
                // Real route = forward + return leg; minutes are the estimate used for all
                // $/hr math, not the card's shown minutes.
                RouteLine(
                    label = "Real (incl. return)",
                    miles = metrics.realMiles,
                    minutes = metrics.estimatedMinutes,
                    stops = 0,
                    showStops = false,
                    isValid = true,
                )
            }

            // Make extra-time additions explicit so the user sees why "estimated real" is bigger.
            val extra = entry.extraMinutes.toIntOrNull() ?: 0
            if (extra > 0 && validity.isValid) {
                Text(
                    "Includes +$extra min shopping/wait",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // One-line reason
            Text(
                score.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 2x2 metric grid — dashes when invalid. In gasOnlyMode, gas-only profit leads
            // and full-cost is shown below as reference. In standard mode, full-cost leads.
            if (gasOnlyMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue(
                        "Profit / hr (gas only)",
                        Format.rateOrDash(metrics.profitPerHourGasOnly, validity.isValid),
                        Modifier.weight(1f),
                    )
                    MetricLabelValue(
                        "Profit after gas",
                        Format.moneyOrDash(metrics.cashAfterGas, validity.isValid),
                        Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue(
                        "Full-cost profit / hr",
                        Format.rateOrDash(metrics.profitPerHour, validity.isValid),
                        Modifier.weight(1f),
                    )
                    MetricLabelValue(
                        "Profit after car costs",
                        Format.moneyOrDash(metrics.conservativeProfit, validity.isValid),
                        Modifier.weight(1f),
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetricLabelValue(
                        "Profit / hr (after car costs)",
                        Format.rateOrDash(metrics.profitPerHour, validity.isValid),
                        Modifier.weight(1f),
                    )
                    MetricLabelValue(
                        "Profit after car costs",
                        Format.moneyOrDash(metrics.conservativeProfit, validity.isValid),
                        Modifier.weight(1f),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MetricLabelValue(
                    "Gross / hr (before costs)",
                    Format.rateOrDash(metrics.payPerHour, validity.isValid),
                    Modifier.weight(1f),
                )
                MetricLabelValue(
                    "$ / mile",
                    Format.moneyOrDash(metrics.payPerMile, validity.isValid),
                    Modifier.weight(1f),
                )
            }

            // When the return leg is a default guess, the single profit/hr number is false
            // precision — show the best/worst spread instead of pretending we know.
            if (validity.isValid && metrics.returnSource == "default") {
                Text(
                    "\$%.0f–%.0f/hr profit depending on return leg".format(
                        minOf(metrics.profitPerHourWorst, metrics.profitPerHourBest),
                        maxOf(metrics.profitPerHourWorst, metrics.profitPerHourBest),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Payout allocation — only when we have real numbers to split. Hidden for invalid
            // entries since the dollar amounts would all be zero.
            if (validity.isValid) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AllocationBlock(allocation = allocation)
            }

            WarningChips(buildWarningChips(input, metrics, validity, score, isBest, ocrStatus, maxDropOffs))

            // Quick-adjust chips — only when valid, since adjusting an invalid offer would still
            // leave it unrankable. Compact toggles update the entry in place.
            if (validity.isValid) {
                QuickAdjustRow(entry = entry, onChange = onChange)
            }

            // Action row varies by state.
            ActionRow(
                decision = score.decision,
                isBest = isBest,
                isValid = validity.isValid,
                onStartTrip = onStartTrip,
                onToggleEdit = onToggleEdit,
                onDelete = onDelete,
            )

            AnimatedVisibility(visible = entry.expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    OfferEditor(entry = entry, onChange = onChange, areaOptions = areaOptions)
                }
            }
        }
    }
}

@Composable
private fun ActionRow(
    decision: Decision,
    isBest: Boolean,
    isValid: Boolean,
    onStartTrip: () -> Unit,
    onToggleEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            !isValid -> {
                Button(
                    onClick = onToggleEdit,
                    modifier = Modifier.weight(1.5f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Outlined.WarningAmber, null)
                    Spacer(Modifier.padding(end = 6.dp))
                    Text("Fix OCR")
                }
                DeleteIconButton(onDelete)
            }
            decision == Decision.REJECT -> {
                EditButton(weight = 1f, onClick = onToggleEdit)
                OutlinedButton(
                    onClick = onStartTrip,
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Start anyway") }
                DeleteIconButton(onDelete)
            }
            decision == Decision.ACCEPT && isBest -> {
                Button(
                    onClick = onStartTrip,
                    modifier = Modifier.weight(1.6f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Outlined.PlayArrow, null)
                    Spacer(Modifier.padding(end = 6.dp))
                    Text("Start Trip")
                }
                EditButton(weight = 1f, onClick = onToggleEdit)
                DeleteIconButton(onDelete)
            }
            decision == Decision.ACCEPT -> {
                FilledTonalButton(
                    onClick = onStartTrip,
                    modifier = Modifier.weight(1.4f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Outlined.PlayArrow, null)
                    Spacer(Modifier.padding(end = 6.dp))
                    Text("Start Trip")
                }
                EditButton(weight = 1f, onClick = onToggleEdit)
                DeleteIconButton(onDelete)
            }
            else -> {
                EditButton(weight = 1f, onClick = onToggleEdit)
                OutlinedButton(
                    onClick = onStartTrip,
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Icon(Icons.Outlined.PlayArrow, null)
                    Spacer(Modifier.padding(end = 6.dp))
                    Text("Start Trip")
                }
                DeleteIconButton(onDelete)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.EditButton(weight: Float, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.weight(weight),
        shape = RoundedCornerShape(14.dp),
    ) {
        Icon(Icons.Outlined.Edit, null)
        Spacer(Modifier.padding(end = 6.dp))
        Text("Edit")
    }
}

@Composable
private fun DeleteIconButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.height(40.dp),
        shape = RoundedCornerShape(14.dp),
    ) {
        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete")
    }
}

@Composable
private fun BestBadge() {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = decisionColors().bestAccent,
        contentColor = MaterialTheme.colorScheme.surface,
    ) {
        Text(
            "BEST",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
private fun RouteLine(
    label: String,
    miles: Double,
    minutes: Int,
    stops: Int,
    showStops: Boolean,
    isValid: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        val parts = buildList {
            add(if (miles > 0) Format.miles(miles) else "-- mi")
            add(if (minutes > 0) Format.minutes(minutes) else "-- min")
            if (showStops) add(if (stops > 0) Format.stops(stops) else "-- stops")
        }
        Text(
            parts.joinToString(" · "),
            style = MaterialTheme.typography.bodyLarge,
            color = if (isValid) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun buildWarningChips(
    input: OfferInput,
    metrics: OfferMetrics,
    validity: OfferValidity,
    score: ScoreResult,
    isBest: Boolean,
    ocrStatus: OcrStatus,
    maxDropOffs: Int = 12,
): List<String> {
    if (!validity.isValid) {
        // OCR-failure chips first, then any user-flagged conditions.
        return buildList {
            add("Needs OCR review")
            if ("miles" in validity.missing) add("Missing miles")
            if ("minutes" in validity.missing) add("Missing minutes")
        }
    }

    return buildList {
        // Soft OCR warning sits at the top of the chip row so the driver double-checks before
        // trusting the metrics. The offer is still ranked — the chip just nudges.
        if (ocrStatus == OcrStatus.CHECK_OCR) add("Check OCR")

        if (isBest && score.decision == Decision.ACCEPT) add("Best value")

        // Quality signals
        if (metrics.payPerMile >= 1.5) add("Good \$/mile")
        if (metrics.payPerMile in 0.0..1.0 && input.pay > 0) add("Low \$/mile")
        if (metrics.conservativeProfit < 5 && metrics.conservativeProfit >= 0) add("Low profit")

        // Route warnings
        if (metrics.realMiles > 25) add("High miles")
        else if (metrics.realMiles > 15) add("Long route")

        // User flags
        if (input.shopping) add("Shopping")
        if (input.apartment) add("Apartment")

        // Fatigue warning: informational only, no score change.
        val dropOffs = (input.stops - 1).coerceAtLeast(1)
        if (maxDropOffs > 0 && dropOffs > maxDropOffs) add("Too many drop-offs")
    }.take(6) // Cap so cards stay clean.
}

/**
 * Compact in-card chips for the most common driver corrections. Tapping a chip mutates the
 * entry directly so the metrics row above re-renders without leaving the card. Keeps the full
 * editor for less-common corrections behind the Edit button.
 */
@Composable
private fun QuickAdjustRow(entry: OfferEntry, onChange: (OfferEntry) -> Unit) {
    val currentExtra = entry.extraMinutes.toIntOrNull() ?: 0
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        QuickActionChip(label = "+5 min", on = false) {
            onChange(entry.copy(extraMinutes = (currentExtra + 5).toString()))
        }
        QuickActionChip(label = "+10 min", on = false) {
            onChange(entry.copy(extraMinutes = (currentExtra + 10).toString()))
        }
        QuickActionChip(label = "Shopping", on = entry.shopping) {
            onChange(entry.copy(shopping = !entry.shopping))
        }
        QuickActionChip(label = "Apt", on = entry.apartment) {
            onChange(entry.copy(apartment = !entry.apartment))
        }
    }
}

@Composable
private fun QuickActionChip(label: String, on: Boolean, onClick: () -> Unit) {
    val bg = if (on) MaterialTheme.colorScheme.primary
             else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (on) MaterialTheme.colorScheme.onPrimary
             else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        contentColor = fg,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}
