package com.sparkdecision.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The currently-running trip. Lives outside Room because there is at most one of them and it
 * needs to survive process death (e.g. you accept an offer, lock your phone, deliver, come back).
 */
data class ActiveTrip(
    val pay: Double,
    val shownMiles: Double,
    val shownMinutes: Int,
    val stops: Int,
    val orderType: String,
    val decisionScore: Int,
    val startTimestamp: Long,
    val odometerStart: Double?,
    /** When the user tapped "I'm at the store" in our active-trip banner. */
    val arrivedAtStoreAt: Long? = null,
    /** When the user tapped "Left the store". */
    val leftStoreAt: Long? = null,
    /** Drop-off arrival times, in order. Length grows as the user taps each drop-off button. */
    val dropOffMillis: List<Long> = emptyList(),
    /**
     * v4.1: destination area display name (e.g. "Canton"), selected by the driver at offer
     * entry or trip start. At trip end, combined with odometer data to feed the measured
     * return-distance cache. Null when unknown.
     */
    val destinationArea: String? = null,
    /**
     * When true, the trip's return leg is not counted as a cost — the driver ended near home
     * (or another convenient location) rather than driving back to the store.
     */
    val endsNearHome: Boolean = false,
) {
    /**
     * v3.19: actual delivery drop-off count. Spark's `stops` value includes the Walmart
     * pickup as stop #1, so a "2 stops" offer has 1 drop-off and "9 stops" has 8. All
     * banner UI / sub-phase logic should iterate over this, NOT raw stops.
     */
    val totalDropOffs: Int get() = (stops - 1).coerceAtLeast(1)
    val nextDropOffIndex: Int get() = dropOffMillis.size
    val allDropOffsDone: Boolean get() = dropOffMillis.size >= totalDropOffs
}

class ActiveTripStore private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("active_trip", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<ActiveTrip?> = _state

    fun start(trip: ActiveTrip) {
        prefs.edit {
            putBoolean(KEY_PRESENT, true)
            putString(KEY_ORDER_TYPE, trip.orderType)
            putFloat(KEY_PAY, trip.pay.toFloat())
            putFloat(KEY_SHOWN_MILES, trip.shownMiles.toFloat())
            putInt(KEY_SHOWN_MIN, trip.shownMinutes)
            putInt(KEY_STOPS, trip.stops)
            putInt(KEY_SCORE, trip.decisionScore)
            putLong(KEY_START_TS, trip.startTimestamp)
            if (trip.odometerStart != null) putFloat(KEY_ODO_START, trip.odometerStart.toFloat())
            else remove(KEY_ODO_START)
            if (trip.destinationArea != null) putString(KEY_DEST_AREA, trip.destinationArea)
            else remove(KEY_DEST_AREA)
            putBoolean(KEY_ENDS_NEAR_HOME, trip.endsNearHome)
            remove(KEY_AT_STORE)
            remove(KEY_LEFT_STORE)
            remove(KEY_DROPOFFS)
        }
        _state.value = trip
    }

    fun setOdometerStart(value: Double?) {
        val current = _state.value ?: return
        val updated = current.copy(odometerStart = value)
        prefs.edit {
            if (value != null) putFloat(KEY_ODO_START, value.toFloat()) else remove(KEY_ODO_START)
        }
        _state.value = updated
    }

    /** Record "I'm at the store" with the current epoch. Idempotent — second tap is ignored. */
    fun markArrivedAtStore() {
        val current = _state.value ?: return
        if (current.arrivedAtStoreAt != null) return
        val now = System.currentTimeMillis()
        prefs.edit { putLong(KEY_AT_STORE, now) }
        _state.value = current.copy(arrivedAtStoreAt = now)
    }

    fun markLeftStore() {
        val current = _state.value ?: return
        if (current.leftStoreAt != null) return
        val now = System.currentTimeMillis()
        prefs.edit { putLong(KEY_LEFT_STORE, now) }
        _state.value = current.copy(leftStoreAt = now)
    }

    /**
     * Adjust a previously-recorded phase timestamp. Used by the "edit time" controls in the
     * active trip bottom sheet — for when the user forgot to tap "I'm at the store" until 5
     * minutes after they actually arrived.
     */
    fun setArrivedAtStoreAt(epoch: Long) {
        val current = _state.value ?: return
        prefs.edit { putLong(KEY_AT_STORE, epoch) }
        _state.value = current.copy(arrivedAtStoreAt = epoch)
    }

    fun setLeftStoreAt(epoch: Long) {
        val current = _state.value ?: return
        prefs.edit { putLong(KEY_LEFT_STORE, epoch) }
        _state.value = current.copy(leftStoreAt = epoch)
    }

    fun setDropOffAt(index: Int, epoch: Long) {
        val current = _state.value ?: return
        if (index !in current.dropOffMillis.indices) return
        val updated = current.dropOffMillis.toMutableList().also { it[index] = epoch }
        prefs.edit { putString(KEY_DROPOFFS, updated.joinToString(",")) }
        _state.value = current.copy(dropOffMillis = updated)
    }

    /** Append a drop-off arrival timestamp. Caller is responsible for not exceeding `stops`. */
    fun markDropOff() {
        val current = _state.value ?: return
        if (current.allDropOffsDone) return
        val now = System.currentTimeMillis()
        val updated = current.copy(dropOffMillis = current.dropOffMillis + now)
        prefs.edit { putString(KEY_DROPOFFS, updated.dropOffMillis.joinToString(",")) }
        _state.value = updated
    }

    /**
     * v3.20: recovery for when Spark's offer card said N stops but the actual route had more
     * drop-offs than that. Bumps `stops` by 1, which (via totalDropOffs = stops - 1) opens one
     * more drop-off button in the banner so the user can keep going instead of being forced
     * to End-trip early. Persists so the saved Trip row reflects the corrected count for
     * calibration. Idempotent in the trivial sense — multiple taps just add multiple slots.
     */
    fun addUnexpectedDropOff() {
        val current = _state.value ?: return
        val updated = current.copy(stops = current.stops + 1)
        prefs.edit { putInt(KEY_STOPS, updated.stops) }
        _state.value = updated
    }

    fun clear() {
        prefs.edit { clear() }
        _state.value = null
    }

    private fun load(): ActiveTrip? {
        if (!prefs.getBoolean(KEY_PRESENT, false)) return null
        return ActiveTrip(
            pay = prefs.getFloat(KEY_PAY, 0f).toDouble(),
            shownMiles = prefs.getFloat(KEY_SHOWN_MILES, 0f).toDouble(),
            shownMinutes = prefs.getInt(KEY_SHOWN_MIN, 0),
            stops = prefs.getInt(KEY_STOPS, 1),
            orderType = prefs.getString(KEY_ORDER_TYPE, "").orEmpty(),
            decisionScore = prefs.getInt(KEY_SCORE, 0),
            startTimestamp = prefs.getLong(KEY_START_TS, System.currentTimeMillis()),
            odometerStart = if (prefs.contains(KEY_ODO_START))
                prefs.getFloat(KEY_ODO_START, 0f).toDouble() else null,
            arrivedAtStoreAt = if (prefs.contains(KEY_AT_STORE)) prefs.getLong(KEY_AT_STORE, 0L) else null,
            leftStoreAt = if (prefs.contains(KEY_LEFT_STORE)) prefs.getLong(KEY_LEFT_STORE, 0L) else null,
            dropOffMillis = prefs.getString(KEY_DROPOFFS, null)
                ?.split(',')
                ?.mapNotNull { it.trim().toLongOrNull() }
                ?: emptyList(),
            destinationArea = prefs.getString(KEY_DEST_AREA, null)?.takeIf { it.isNotBlank() },
            endsNearHome = prefs.getBoolean(KEY_ENDS_NEAR_HOME, false),
        )
    }

    companion object {
        /**
         * v3.15: singleton accessor. Prior to this, TripsViewModel created its own store
         * instance and ActiveTripBanner created another. Each had its own _state
         * MutableStateFlow, so a `clear()` from one (e.g., end-trip in the Trips tab) did
         * NOT update the other — the banner kept showing the active trip even after it had
         * been ended. Singleton guarantees all observers see one source of truth.
         */
        @Volatile private var INSTANCE: ActiveTripStore? = null

        fun get(context: Context): ActiveTripStore = INSTANCE ?: synchronized(this) {
            INSTANCE ?: ActiveTripStore(context).also { INSTANCE = it }
        }

        private const val KEY_PRESENT = "present"
        private const val KEY_PAY = "pay"
        private const val KEY_SHOWN_MILES = "shown_miles"
        private const val KEY_SHOWN_MIN = "shown_min"
        private const val KEY_STOPS = "stops"
        private const val KEY_ORDER_TYPE = "order_type"
        private const val KEY_SCORE = "score"
        private const val KEY_START_TS = "start_ts"
        private const val KEY_ODO_START = "odo_start"
        private const val KEY_AT_STORE = "at_store_ts"
        private const val KEY_LEFT_STORE = "left_store_ts"
        private const val KEY_DROPOFFS = "dropoff_ts_csv"
        private const val KEY_DEST_AREA = "dest_area"
        private const val KEY_ENDS_NEAR_HOME = "ends_near_home"
    }
}
