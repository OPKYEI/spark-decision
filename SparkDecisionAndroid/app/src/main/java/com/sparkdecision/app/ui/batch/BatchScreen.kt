package com.sparkdecision.app.ui.batch

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.AreaCoords
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.data.ReturnDistanceResolver
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Allocation
import com.sparkdecision.app.domain.Calibration
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.OfferValidity
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.domain.OcrStatus
import com.sparkdecision.app.domain.allocationFor
import com.sparkdecision.app.domain.metrics
import com.sparkdecision.app.domain.ocrStatus
import com.sparkdecision.app.domain.scoreOffer
import com.sparkdecision.app.domain.validity

private data class Ranked(
    val rank: Int,
    val entry: OfferEntry,
    val input: OfferInput,
    val metrics: OfferMetrics,
    val score: ScoreResult,
    val validity: OfferValidity,
    val ocrStatus: OcrStatus,
    val allocation: Allocation,
)

@Composable
fun BatchScreen(
    onStartTrip: (ActiveTrip) -> Unit,
    contentPadding: PaddingValues,
    viewModel: BatchViewModel,
) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val view by viewModel.view.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val ocrBusy by viewModel.ocrBusy.collectAsStateWithLifecycle()
    val ocrError by viewModel.ocrError.collectAsStateWithLifecycle()
    val importSummary by viewModel.lastImportSummary.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val settings by SettingsStore.get(ctx).state.collectAsStateWithLifecycle()
    val rawCalibration by CalibrationStore.state.collectAsStateWithLifecycle()
    val calibration = if (settings.useLearnedCalibration) rawCalibration else Calibration.NONE

    // v4.1 Section D3: return-leg resolution inputs for the optional destination-area field.
    val areaCoords = remember(ctx) { AreaCoords.load(ctx) }
    val returnCache by remember(ctx) {
        AppDatabase.get(ctx).returnDistanceDao().observeAll()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val areaOptions = remember(areaCoords, returnCache) {
        (areaCoords.values.map { it.displayName } + returnCache.map { it.displayName })
            .distinct().sorted()
    }

    LaunchedEffect(Unit) { viewModel.ensureNonEmpty() }

    // v3.7: screenshot import removed. Manual Add offer button on the HeaderActions row
    // covers the multi-offer manual ranking workflow.

    // Compute ranking. Valid offers ranked first by score then $/mile; invalid offers stable
    // order at the bottom. Only valid offers get a real rank number; invalid get rank=0.
    val ranked: List<Ranked> = remember(entries, settings, calibration, returnCache) {
        val computed = entries.map { e ->
            val resolved = ReturnDistanceResolver.resolveFromLoaded(
                e.destinationArea, returnCache, areaCoords, settings,
            )
            val input = e.toInput().let { base ->
                if (resolved != null) base.copy(
                    resolvedReturnMiles = resolved.miles,
                    resolvedReturnSource = resolved.source,
                ) else base
            }
            val v = input.validity()
            val m = input.metrics(settings, calibration)
            val s = scoreOffer(input, m, settings)
            val o = input.ocrStatus()
            val a = allocationFor(m, settings)
            Quad(e, input, m, s, v, o, a)
        }
        val valid = computed.filter { it.validity.isValid }
            .sortedWith(
                compareByDescending<Quad> { it.score.score }
                    .thenByDescending { it.metrics.payPerMile }
            )
        val invalid = computed.filter { !it.validity.isValid }

        val out = mutableListOf<Ranked>()
        valid.forEachIndexed { i, q -> out += Ranked(i + 1, q.entry, q.input, q.metrics, q.score, q.validity, q.ocrStatus, q.allocation) }
        invalid.forEach { q -> out += Ranked(0, q.entry, q.input, q.metrics, q.score, q.validity, q.ocrStatus, q.allocation) }
        out
    }
    val validCount = ranked.count { it.validity.isValid }
    val needsReviewCount = ranked.size - validCount
    val best = ranked.firstOrNull { it.validity.isValid && it.rank == 1 }

    val visible: List<Ranked> = remember(ranked, filter) {
        if (filter == RankFilter.All) ranked
        else ranked.filter { filter.matches(it.score.decision) }
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(importSummary) {
        importSummary?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissImportSummary()
        }
    }

    Box(Modifier.fillMaxSize().padding(contentPadding)) {
        Column(Modifier.fillMaxSize()) {
            Header(view = view, count = entries.size)
            HeaderActions(
                view = view,
                ocrBusy = false,
                onAddBlank = viewModel::addBlank,
                onPickImages = {},
                onSwitchToReview = { viewModel.setView(BatchView.Review) },
                onSwitchToRanked = { viewModel.setView(BatchView.Ranked) },
                onClearAll = { viewModel.clearAll(); viewModel.ensureNonEmpty() },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (entries.isEmpty()) {
                    item { EmptyHint() }
                } else when (view) {
                    BatchView.Review -> {
                        itemsIndexed(entries, key = { _, e -> e.id }) { i, e ->
                            ReviewCard(
                                index = i,
                                entry = e,
                                onChange = { newEntry -> viewModel.update(e.id) { newEntry } },
                                onDelete = { viewModel.remove(e.id) },
                                areaOptions = areaOptions,
                            )
                        }
                        item { Spacer(Modifier.height(40.dp)) }
                    }
                    BatchView.Ranked -> {
                        item {
                            TopSummary(
                                bestPay = best?.input?.pay,
                                bestMetrics = best?.metrics,
                                bestScore = best?.score,
                                needsReviewCount = needsReviewCount,
                                validCount = validCount,
                            )
                        }
                        item {
                            FilterRow(filter = filter, onSelect = viewModel::setFilter, ranked = ranked)
                        }
                        items(visible, key = { it.entry.id }) { r ->
                            RankedCard(
                                rank = r.rank,
                                isBest = r.validity.isValid && r.rank == 1 && validCount > 1,
                                entry = r.entry,
                                input = r.input,
                                metrics = r.metrics,
                                score = r.score,
                                validity = r.validity,
                                ocrStatus = r.ocrStatus,
                                allocation = r.allocation,
                                maxDropOffs = settings.maxDropOffs,
                                gasOnlyMode = settings.gasOnlyMode,
                                areaOptions = areaOptions,
                                onChange = { newEntry -> viewModel.update(r.entry.id) { newEntry } },
                                onToggleEdit = { viewModel.toggleExpanded(r.entry.id) },
                                onStartTrip = {
                                    onStartTrip(
                                        ActiveTrip(
                                            pay = r.input.pay,
                                            shownMiles = r.input.sparkMiles,
                                            shownMinutes = r.input.sparkMinutes,
                                            stops = r.input.stops,
                                            orderType = r.input.orderType.ifBlank { "Delivery" },
                                            decisionScore = r.score.score,
                                            startTimestamp = System.currentTimeMillis(),
                                            odometerStart = null,
                                            destinationArea = r.entry.destinationArea.ifBlank { null },
                                        )
                                    )
                                },
                                onDelete = { viewModel.remove(r.entry.id) },
                            )
                        }
                        if (visible.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Text(
                                        "No offers match \"${filter.label}\".",
                                        modifier = Modifier.padding(16.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(40.dp)) }
                    }
                }
            }
        }

        if (ocrBusy) BusyOverlay()

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        )
    }

    if (ocrError != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissError() },
            confirmButton = { TextButton(onClick = { viewModel.dismissError() }) { Text("OK") } },
            title = { Text("OCR") },
            text = { Text(ocrError!!) },
        )
    }
}

private data class Quad(
    val entry: OfferEntry,
    val input: OfferInput,
    val metrics: OfferMetrics,
    val score: ScoreResult,
    val validity: OfferValidity,
    val ocrStatus: OcrStatus,
    val allocation: Allocation,
)

@Composable
private fun Header(view: BatchView, count: Int) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            when (view) {
                BatchView.Review -> if (count > 1) "Review extracted offers" else "Add offer"
                BatchView.Ranked -> "Ranked offers"
            },
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            when (view) {
                BatchView.Review -> "Edit any field, then tap Rank."
                BatchView.Ranked -> "Best on top. Tap Edit on a card to tweak it."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HeaderActions(
    view: BatchView,
    ocrBusy: Boolean,
    onAddBlank: () -> Unit,
    onPickImages: () -> Unit,
    onSwitchToReview: () -> Unit,
    onSwitchToRanked: () -> Unit,
    onClearAll: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // v3.7: screenshot import removed. Auto-capture from the live verdict notification
        // handles multi-offer screens automatically; this tab is now for manually adding and
        // ranking offers when needed.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onAddBlank,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Outlined.Add, null)
                Spacer(Modifier.size(6.dp))
                Text("Add offer")
            }
        }

        when (view) {
            BatchView.Review -> {
                Button(
                    onClick = onSwitchToRanked,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Rank these offers", style = MaterialTheme.typography.titleMedium)
                }
            }
            BatchView.Ranked -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onSwitchToReview,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Back to review") }
                    OutlinedButton(
                        onClick = onClearAll,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Clear all") }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(
    filter: RankFilter,
    onSelect: (RankFilter) -> Unit,
    ranked: List<Ranked>,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RankFilter.values().forEach { f ->
            val count = if (f == RankFilter.All) ranked.size
                        else ranked.count { f.matches(it.score.decision) }
            FilterChip(
                selected = filter == f,
                onClick = { onSelect(f) },
                label = { Text("${f.label} · $count") },
            )
        }
    }
}

@Composable
private fun EmptyHint() {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "No offers yet",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "Tap Add offer above to enter an offer manually. Most Spark offers will " +
                    "show up automatically via the verdict notification — this screen is " +
                    "for manual comparisons.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun BusyOverlay() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.25f),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Reading screenshots…")
                }
            }
        }
    }
}
