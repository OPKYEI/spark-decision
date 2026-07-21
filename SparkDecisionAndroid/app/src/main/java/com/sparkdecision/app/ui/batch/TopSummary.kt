package com.sparkdecision.app.ui.batch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.ui.Format
import com.sparkdecision.app.ui.theme.decisionColors

/**
 * One-glance summary that sits above the ranked list. Surfaces the best valid offer plus a
 * count of offers that need OCR review — the goal is "in 3 seconds I know which offer is best
 * and which offers I need to fix".
 */
@Composable
fun TopSummary(
    bestPay: Double?,
    bestMetrics: OfferMetrics?,
    bestScore: ScoreResult?,
    needsReviewCount: Int,
    validCount: Int,
    modifier: Modifier = Modifier,
) {
    val accent = decisionColors().bestAccent
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (validCount > 0) BorderStroke(2.dp, accent) else null,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (validCount == 0) {
                Text("No valid offers yet", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Fix OCR fields to rank.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = accent,
                        contentColor = MaterialTheme.colorScheme.surface,
                    ) {
                        Text(
                            "BEST OFFER",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
                if (bestPay != null && bestMetrics != null && bestScore != null) {
                    // Profit/hr is the decision metric — it leads; gross is labeled or omitted.
                    Text(
                        listOf(
                            Format.money(bestPay),
                            "\$%.0f/hr profit".format(bestMetrics.profitPerHour),
                            "Profit ${Format.money(bestMetrics.conservativeProfit)} after car costs",
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "${Format.money(bestMetrics.payPerMile)}/mi · " +
                            "${Format.rate(bestMetrics.payPerHour)} gross before costs",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        bestScore.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (needsReviewCount > 0) {
                Spacer(Modifier.padding(top = 2.dp))
                val plural = if (needsReviewCount == 1) "offer needs" else "offers need"
                Text(
                    "$needsReviewCount $plural review and " +
                        if (needsReviewCount == 1) "was excluded from ranking." else "were excluded from ranking.",
                    style = MaterialTheme.typography.labelMedium,
                    color = decisionColors().onMaybe,
                )
            }
        }
    }
}
