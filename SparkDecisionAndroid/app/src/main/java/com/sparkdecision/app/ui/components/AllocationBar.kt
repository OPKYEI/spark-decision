package com.sparkdecision.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sparkdecision.app.domain.Allocation
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.theme.decisionColors

/**
 * Compact horizontal stacked-bar visualization of an [Allocation]. Each segment is sized in
 * proportion to its dollar value relative to the gross pay; segments < 2% of the bar collapse
 * to a 2% minimum so they're still visible. Restrained Material 3 styling — readable in dark.
 */
@Composable
fun AllocationBar(
    allocation: Allocation,
    modifier: Modifier = Modifier,
) {
    val palette = decisionColors()
    val gross = allocation.grossPay.coerceAtLeast(0.01)

    // Map each non-zero bucket to (label, weight, fill, on-fill).
    val segments = buildList {
        val gas = allocation.gasReserve.coerceAtLeast(0.0)
        val car = allocation.carReserve.coerceAtLeast(0.0)
        val tax = allocation.taxReserve.coerceAtLeast(0.0)
        val safe = allocation.safeToSpendProfit.coerceAtLeast(0.0)
        if (gas > 0)  add(Segment("Gas",   gas,   palette.maybeBg, palette.onMaybe))
        if (car > 0)  add(Segment("Car",   car,   palette.reviewBg, palette.onReview))
        if (tax > 0)  add(Segment("Tax",   tax,   palette.rejectBg, palette.onReject))
        if (safe > 0) add(Segment("Safe",  safe,  palette.acceptBg, palette.onAccept))
        if (allocation.safeToSpendProfit < 0)
            add(Segment("Loss", -allocation.safeToSpendProfit, palette.rejectBg, palette.onReject))
    }
    if (segments.isEmpty()) return

    // Normalize weights, with a floor so tiny segments don't disappear.
    val rawWeights = segments.map { (it.value / gross).coerceIn(0.0, 1.0) }
    val withFloor = rawWeights.map { it.coerceAtLeast(0.02f.toDouble()) }
    val weightSum = withFloor.sum()
    val finalWeights = withFloor.map { it / weightSum }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp)),
        ) {
            segments.forEachIndexed { i, seg ->
                Box(
                    modifier = Modifier
                        .weight(finalWeights[i].toFloat())
                        .fillMaxHeight()
                        .background(seg.fill),
                )
            }
        }
    }
}

/**
 * Full "Where this payout should go" block — bar + per-bucket lines. Designed to drop into a
 * card without extra wrapping.
 */
@Composable
fun AllocationBlock(
    allocation: Allocation,
    modifier: Modifier = Modifier,
) {
    val palette = decisionColors()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Where this payout should go",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AllocationBar(allocation = allocation)

        AllocationLine("Gas reserve", allocation.gasReserve, swatch = palette.maybeBg)
        AllocationLine("Car maintenance reserve", allocation.carReserve, swatch = palette.reviewBg)
        if (allocation.taxReserve > 0) {
            AllocationLine("Tax reserve", allocation.taxReserve, swatch = palette.rejectBg)
        }
        AllocationLine(
            "Safe-to-spend profit",
            allocation.safeToSpendProfit,
            swatch = palette.acceptBg,
            emphasize = true,
        )
    }
}

@Composable
private fun AllocationLine(
    label: String,
    value: Double,
    swatch: Color,
    emphasize: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = swatch,
            modifier = Modifier.padding(end = 0.dp),
        ) {
            Box(modifier = Modifier.width(10.dp).height(10.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            Format.money(value),
            style = if (emphasize) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private data class Segment(val label: String, val value: Double, val fill: Color, val onFill: Color)
