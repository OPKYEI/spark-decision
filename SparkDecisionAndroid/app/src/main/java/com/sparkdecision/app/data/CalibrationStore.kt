package com.sparkdecision.app.data

import com.sparkdecision.app.domain.Calibration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Singleton wrapper around the latest [Calibration]. Updated whenever the trip list changes —
 * see [com.sparkdecision.app.ui.trips.TripsViewModel] which observes the DAO and pushes here.
 *
 * Rest of the app reads only — no view model needs DAO access just to compute calibration.
 */
object CalibrationStore {
    private val _state = MutableStateFlow(Calibration.NONE)
    val state: StateFlow<Calibration> = _state

    fun update(trips: List<Trip>) {
        _state.value = CalibrationCalculator.from(trips)
    }
}
