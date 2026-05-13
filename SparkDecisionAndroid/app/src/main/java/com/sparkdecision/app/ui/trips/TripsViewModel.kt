package com.sparkdecision.app.ui.trips

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.ActiveTripStore
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.data.Insights
import com.sparkdecision.app.data.InsightsCalculator
import com.sparkdecision.app.data.MoneySplitStats
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.data.StatsPeriod
import com.sparkdecision.app.data.Trip
import com.sparkdecision.app.data.TripStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TripsViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.get(app).tripDao()
    private val settings = SettingsStore.get(app)
    val activeStore = ActiveTripStore(app)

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
    }

    /**
     * v3.10: start an active trip AND flag the matching CapturedOffer as accepted. Used by
     * the notification-tap and capture-prefill StartTripDialog paths — those came from a real
     * Spark offer the user is now committing to. Not used by Single/Batch's Start Trip
     * button since those flows might be hypothetical price-checks, not actual accepts.
     */
    fun startTripAndMarkAccepted(trip: ActiveTrip) {
        activeStore.start(trip)
        viewModelScope.launch(Dispatchers.IO) {
            val capturesDao = AppDatabase.get(getApplication()).capturedOfferDao()
            val sinceMs = System.currentTimeMillis() - 5L * 60_000L
            val match = capturesDao.findRecentUnacceptedMatching(
                pay = trip.pay,
                miles = trip.shownMiles,
                minutes = trip.shownMinutes,
                stops = trip.stops,
                sinceMs = sinceMs,
            )
            match?.let { capturesDao.markAcceptedById(it.id) }
        }
    }

    fun setOdometerStart(value: Double?) {
        activeStore.setOdometerStart(value)
    }

    fun cancelActive() {
        activeStore.clear()
    }

    fun endTrip(
        odometerEnd: Double?,
        gasPricePerGallon: Double,
        worthIt: Boolean,
        notes: String,
    ) {
        val current = active.value ?: return
        val now = System.currentTimeMillis()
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
        )
        viewModelScope.launch(Dispatchers.IO) {
            dao.insert(trip)
            activeStore.clear()
        }
    }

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
}
