package com.sparkdecision.app.ui.batch

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.ocr.OfferOcr
import com.sparkdecision.app.ocr.ParsedOffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/** Two phases of the batch flow. */
enum class BatchView {
    /** Editable cards with the full form visible — used right after import or for manual entry. */
    Review,

    /** Compact ranked summary cards. Edit happens inline per card. */
    Ranked,
}

class BatchViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = SettingsStore.get(app)
    private val nextId = AtomicLong(1)

    private val _entries = MutableStateFlow<List<OfferEntry>>(emptyList())
    val entries: StateFlow<List<OfferEntry>> = _entries.asStateFlow()

    private val _view = MutableStateFlow(BatchView.Review)
    val view: StateFlow<BatchView> = _view.asStateFlow()

    private val _filter = MutableStateFlow(RankFilter.All)
    val filter: StateFlow<RankFilter> = _filter.asStateFlow()

    fun setFilter(f: RankFilter) { _filter.value = f }

    private val _ocrError = MutableStateFlow<String?>(null)
    val ocrError: StateFlow<String?> = _ocrError.asStateFlow()

    private val _ocrBusy = MutableStateFlow(false)
    val ocrBusy: StateFlow<Boolean> = _ocrBusy.asStateFlow()

    /** Number of OCR images processed in the most recent import — surfaced to the snackbar. */
    private val _lastImportSummary = MutableStateFlow<String?>(null)
    val lastImportSummary: StateFlow<String?> = _lastImportSummary.asStateFlow()

    fun setView(v: BatchView) { _view.value = v }

    fun addBlank() {
        val s = settings.current()
        _entries.update { it + blankEntry(s.defaultRoundTrip, s.defaultExtraShoppingMinutes) }
        _view.value = BatchView.Review
    }

    fun update(id: Long, transform: (OfferEntry) -> OfferEntry) {
        _entries.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    fun toggleExpanded(id: Long) {
        update(id) { it.copy(expanded = !it.expanded) }
    }

    fun remove(id: Long) {
        _entries.update { list -> list.filter { it.id != id } }
    }

    fun clearAll() {
        _entries.value = emptyList()
        _view.value = BatchView.Review
    }

    /**
     * Run OCR over one or many shared/ picked images. Results across all images are merged and
     * de-duplicated against existing entries by (pay, miles, minutes, stops).
     */
    fun importScreenshots(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _ocrBusy.value = true
        _ocrError.value = null
        viewModelScope.launch {
            val app = getApplication<Application>()
            val s = settings.current()
            val newEntries = mutableListOf<OfferEntry>()
            var failed = 0
            for (uri in uris) {
                try {
                    val parsed: List<ParsedOffer> = OfferOcr.extractFromImage(app, uri)
                    parsed.forEach { p -> newEntries += parsedToEntry(p, s.defaultExtraShoppingMinutes, s.defaultRoundTrip) }
                } catch (t: Throwable) {
                    failed++
                }
            }

            if (newEntries.isEmpty()) {
                _ocrError.value =
                    if (failed == uris.size) "OCR failed on all ${uris.size} images."
                    else "No offer cards detected in ${uris.size} image(s). Try cropping to just the offers."
                _ocrBusy.value = false
                return@launch
            }

            _entries.update { existing ->
                val isJustOneBlank = existing.size == 1 && existing[0].pay.isBlank() &&
                    existing[0].sparkMiles.isBlank() && existing[0].sparkMinutes.isBlank()
                val base = if (isJustOneBlank) emptyList() else existing
                mergeDedup(base, newEntries)
            }
            _view.value = BatchView.Review
            _lastImportSummary.value = buildString {
                append("Imported ")
                append(newEntries.size)
                append(if (newEntries.size == 1) " offer" else " offers")
                if (uris.size > 1) append(" from ${uris.size} screenshots")
                if (failed > 0) append(" · $failed image(s) failed")
            }
            _ocrBusy.value = false
        }
    }

    fun dismissError() { _ocrError.value = null }
    fun dismissImportSummary() { _lastImportSummary.value = null }

    /** Add a fresh blank when the offers list is empty so the user always has something to edit. */
    fun ensureNonEmpty() {
        if (_entries.value.isEmpty()) addBlank()
    }

    private fun blankEntry(roundTrip: Boolean, extraMin: Int) = OfferEntry(
        id = nextId.getAndIncrement(),
        roundTrip = roundTrip,
        extraMinutes = extraMin.toString(),
        expanded = true,
    )

    private fun parsedToEntry(p: ParsedOffer, extraShoppingMin: Int, defaultRoundTrip: Boolean): OfferEntry {
        val isShopping = p.orderType?.contains("Shopping", ignoreCase = true) == true
        return OfferEntry(
            id = nextId.getAndIncrement(),
            pay = p.pay?.let { "%.2f".format(it) }.orEmpty(),
            stops = p.stops?.toString() ?: "1",
            sparkMiles = p.miles?.let { "%.1f".format(it) }.orEmpty(),
            sparkMinutes = p.minutes?.toString().orEmpty(),
            extraMinutes = (if (isShopping) extraShoppingMin else 0).toString(),
            orderType = p.orderType.orEmpty(),
            shopping = isShopping,
            roundTrip = defaultRoundTrip,
        )
    }

    private fun mergeDedup(base: List<OfferEntry>, incoming: List<OfferEntry>): List<OfferEntry> {
        val seen = base.map { it.dedupeKey }.toMutableSet()
        val result = base.toMutableList()
        for (e in incoming) {
            // Only dedup when the identity tuple is meaningful (pay + at least one of miles/min).
            val key = e.dedupeKey
            val identityComplete = e.pay.isNotBlank() &&
                (e.sparkMiles.isNotBlank() || e.sparkMinutes.isNotBlank())
            if (identityComplete && key in seen) continue
            if (identityComplete) seen += key
            result += e
        }
        return result
    }
}
