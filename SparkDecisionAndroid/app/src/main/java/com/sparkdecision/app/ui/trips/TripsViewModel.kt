package com.sparkdecision.app.ui.trips

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.ActiveTripStore
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.TripBackup
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.service.ActiveTripForegroundService
import com.sparkdecision.app.data.Insights
import com.sparkdecision.app.data.InsightsCalculator
import com.sparkdecision.app.data.MoneySplitStats
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.data.StatsPeriod
import com.sparkdecision.app.data.Trip
import com.sparkdecision.app.data.TripStats
import com.sparkdecision.app.data.normalizeAreaKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TripsViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.get(app).tripDao()
    private val settings = SettingsStore.get(app)
    val activeStore = ActiveTripStore.get(app)

    init {
        // Keep CalibrationStore in sync with the trip log so any screen can read it.
        viewModelScope.launch {
            dao.observeAll().collect { trips -> CalibrationStore.update(trips) }
        }
    }

    val active: StateFlow<ActiveTrip?> = activeStore.state

    val trips: StateFlow<List<Trip>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val stats: StateFlow<TripStats> =
        combine(dao.observeAll(), settings.state) { trips, s ->
            TripStats.from(trips, s.vehicleCostPerMile)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripStats.EMPTY)

    fun moneySplitFor(period: StatsPeriod): StateFlow<MoneySplitStats> =
        combine(dao.observeAll(), settings.state) { trips, s ->
            MoneySplitStats.from(trips, period, s)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MoneySplitStats.empty(period))

    val insights: StateFlow<Insights?> =
        combine(dao.observeAll(), settings.state) { trips, s ->
            InsightsCalculator.from(trips, s)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun startTrip(trip: ActiveTrip) {
        activeStore.start(trip)
        ActiveTripForegroundService.start(getApplication())
    }

    /**
     * v3.12: start an active trip AND flag the corresponding CapturedOffer as accepted. The
     * preferred path is by direct row ID (passed from the notification intent or the capture
     * row tap) — bulletproof, no Double-equality SQL match. Falls back to content-hash match
     * when captureId is 0L (e.g. legacy intents, or pending offers built without an ID).
     */
    fun startTripAndMarkAccepted(trip: ActiveTrip, captureId: Long = 0L) {
        activeStore.start(trip)
        ActiveTripForegroundService.start(getApplication())
        viewModelScope.launch(Dispatchers.IO) {
            val capturesDao = AppDatabase.get(getApplication()).capturedOfferDao()
            if (captureId > 0L) {
                val updated = capturesDao.markAcceptedById(captureId)
                android.util.Log.d(
                    "TripsViewModel",
                    "marked accepted by id=$captureId, updated=$updated",
                )
                return@launch
            }
            // Fallback: content-hash match within the last 5 minutes.
            val sinceMs = System.currentTimeMillis() - 5L * 60_000L
            val match = capturesDao.findRecentUnacceptedMatching(
                pay = trip.pay,
                miles = trip.shownMiles,
                minutes = trip.shownMinutes,
                stops = trip.stops,
                sinceMs = sinceMs,
            )
            if (match != null) {
                capturesDao.markAcceptedById(match.id)
                android.util.Log.d(
                    "TripsViewModel",
                    "marked accepted by content-match id=${match.id} (pay=${trip.pay} miles=${trip.shownMiles})",
                )
            } else {
                android.util.Log.w(
                    "TripsViewModel",
                    "no matching capture to mark accepted (pay=${trip.pay} miles=${trip.shownMiles} minutes=${trip.shownMinutes} stops=${trip.stops})",
                )
            }
        }
    }

    fun setOdometerStart(value: Double?) {
        activeStore.setOdometerStart(value)
    }

    fun cancelActive() {
        activeStore.clear()
        ActiveTripForegroundService.stop(getApplication())
    }

    /**
     * v3.19: end-of-trip is required to carry a non-null ending odometer reading. The two
     * call sites (active-trip banner + Trips-tab End dialog) both validate the input before
     * invoking this; calibration trains on (odometerEnd - odometerStart), so partial data
     * would just be filtered out and waste the user's tap-through anyway.
     */
    fun endTrip(
        odometerEnd: Double,
        gasPricePerGallon: Double,
        worthIt: Boolean,
        notes: String,
    ) {
        val current = active.value ?: return
        val now = System.currentTimeMillis()

        // v4.1 Section D4: feed the measured return-distance cache. The odometer delta minus
        // Spark's forward miles is the return leg. Sanity bounds discard obvious odometer
        // typos (< 0.5 mi) and cross-county nonsense (> 60 mi).
        val destArea = current.destinationArea?.takeIf { it.isNotBlank() }
        val destKey = destArea?.let { normalizeAreaKey(it) }?.takeIf { it.isNotBlank() }
        val actualMiles = current.odometerStart
            ?.takeIf { odometerEnd >= it }
            ?.let { odometerEnd - it }
        // endsNearHome: driver dropped off near home — the odometer delta captures that leg,
        // but it isn't a "return to store" distance we want in the cache.
        val measuredReturn = if (current.endsNearHome) null else actualMiles
            ?.let { it - current.shownMiles }
            ?.takeIf { it in 0.5..60.0 }

        val trip = Trip(
            pay = current.pay,
            shownMiles = current.shownMiles,
            shownMinutes = current.shownMinutes,
            stops = current.stops,
            orderType = current.orderType,
            startTimestamp = current.startTimestamp,
            endTimestamp = now,
            odometerStart = current.odometerStart,
            odometerEnd = odometerEnd,
            gasPricePerGallon = gasPricePerGallon,
            decisionScore = current.decisionScore,
            worthIt = worthIt,
            notes = notes,
            arrivedAtStoreAt = current.arrivedAtStoreAt,
            leftStoreAt = current.leftStoreAt,
            dropOffTimestamps = current.dropOffMillis.joinToString(","),
            destinationAreaKey = destKey,
            measuredReturnMiles = measuredReturn,
        )
        viewModelScope.launch(Dispatchers.IO) {
            dao.insert(trip)
            if (destKey != null && measuredReturn != null) {
                AppDatabase.get(getApplication()).returnDistanceDao()
                    .foldMeasuredReturn(destKey, destArea, measuredReturn)
            }
            activeStore.clear()
            // v3.16: write a fresh CSV snapshot of every trip to Downloads/ on every save
            // so data survives uninstall (Android auto-backup only fires every 24h on
            // idle+charging+WiFi, often too late). User-visible file, no permission needed
            // via MediaStore on Android 10+.
            val all = dao.getAllSync()
            val s = settings.current()
            TripBackup.autoBackup(getApplication(), all, s.gasPricePerGallon, s.mpg, s.vehicleCostPerMile)
        }
    }

    /** Sync (one-shot) read of all trips for the backup writer. */
    suspend fun allTripsOnce(): List<Trip> = dao.getAllSync()

    /**
     * v3.16: restore trips from a previously-exported CSV. Idempotent — existing rows by
     * (startTimestamp, pay) are skipped. Returns the count of NEW trips inserted.
     */
    suspend fun importBackup(uri: android.net.Uri): Int =
        TripBackup.importFromUri(getApplication(), uri)

    /**
     * Called from the active-trip banner's End-trip bottom sheet. Saves a full Trip row using
     * the current settings' gas price, default worthIt=true (user can edit later), and empty
     * notes. All the sub-phase timestamps come from the ActiveTrip state.
     */
    fun endActiveTrip(odometerEnd: Double) {
        endTrip(
            odometerEnd = odometerEnd,
            gasPricePerGallon = settings.current().gasPricePerGallon,
            worthIt = true,
            notes = "",
        )
    }

    fun addManualTrip(
        pay: Double,
        actualMiles: Double?,
        actualMinutes: Int,
        gasPricePerGallon: Double,
        orderType: String,
        worthIt: Boolean,
        notes: String,
    ) {
        val end = System.currentTimeMillis()
        val start = end - actualMinutes.coerceAtLeast(0) * 60_000L
        val odoStart: Double? = if (actualMiles != null && actualMiles >= 0) 0.0 else null
        val odoEnd: Double? = if (actualMiles != null && actualMiles >= 0) actualMiles else null
        val trip = Trip(
            pay = pay,
            shownMiles = 0.0,
            shownMinutes = 0,
            stops = 1,
            orderType = orderType,
            startTimestamp = start,
            endTimestamp = end,
            odometerStart = odoStart,
            odometerEnd = odoEnd,
            gasPricePerGallon = gasPricePerGallon,
            decisionScore = 0,
            worthIt = worthIt,
            notes = notes,
        )
        viewModelScope.launch(Dispatchers.IO) { dao.insert(trip) }
    }

    fun deleteTrip(trip: Trip) {
        viewModelScope.launch(Dispatchers.IO) { dao.delete(trip) }
    }

    /**
     * v3.19: wipe ALL completed trip rows. Used when the user wants calibration to retrain
     * from a clean slate (e.g., early trips had partial/wrong odometer data and were
     * skewing milesMultiplier). Captures are NOT touched — they're a separate dataset.
     * Auto-backup CSVs in Downloads/ are not touched either, so the user can re-import
     * specific historical trips selectively if they change their mind.
     */
    fun clearAllTrips() {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteAll() }
    }
}
