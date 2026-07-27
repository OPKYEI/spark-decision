package com.sparkdecision.app.data

import android.content.Context
import androidx.core.content.edit
import com.sparkdecision.app.domain.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state

    fun current(): Settings = _state.value

    fun update(transform: (Settings) -> Settings) {
        val next = transform(_state.value)
        prefs.edit {
            // Vehicle cost
            putFloat(KEY_GAS, next.gasPricePerGallon.toFloat())
            putFloat(KEY_MPG, next.mpg.toFloat())
            putFloat(KEY_VEHICLE, next.vehicleCostPerMile.toFloat())
            // Time model
            putInt(KEY_EXTRA, next.defaultExtraShoppingMinutes)
            putBoolean(KEY_RT, next.defaultRoundTrip)
            putFloat(KEY_AVG_SPEED, next.avgSpeedMph.toFloat())
            putFloat(KEY_MIN_PER_DROP, next.minPerDropOff.toFloat())
            // Return distance
            putFloat(KEY_STORE_LAT, next.storeLatitude.toFloat())
            putFloat(KEY_STORE_LON, next.storeLongitude.toFloat())
            putFloat(KEY_ROAD_FACTOR, next.ruralRoadFactor.toFloat())
            putFloat(KEY_RETURN_BEST, next.returnMilesBest.toFloat())
            putFloat(KEY_RETURN_NORMAL, next.returnMilesNormal.toFloat())
            putFloat(KEY_RETURN_WORST, next.returnMilesWorst.toFloat())
            // v4 scoring thresholds
            putFloat(KEY_ACCEPT_PPH, next.acceptProfitPerHour.toFloat())
            putFloat(KEY_MAYBE_PPH, next.maybeProfitPerHour.toFloat())
            putFloat(KEY_MIN_PROFIT, next.minAbsoluteProfitAccept.toFloat())
            putInt(KEY_MAX_STOP_PENALTY, next.maxStopPenalty)
            putInt(KEY_MAX_DROPOFFS, next.maxDropOffs)
            // Tax
            putBoolean(KEY_TAX_ON, next.taxReserveEnabled)
            putFloat(KEY_TAX_PCT, next.taxReservePercent.toFloat())
            // Calibration
            putBoolean(KEY_LEARNED, next.useLearnedCalibration)
            // Auto-capture
            putBoolean(KEY_AUTOCAPTURE, next.autoCaptureEnabled)
            putBoolean(KEY_BG_ALERTS, next.backgroundAlertsEnabled)
            putBoolean(KEY_AUTO_OPEN, next.autoOpenSpark)
            // Gas-only mode
            putBoolean(KEY_GAS_ONLY, next.gasOnlyMode)
            // Vestigial
            putBoolean(KEY_AUTO_ACCEPT, next.autoAcceptEnabled)
            putBoolean(KEY_AUTO_ACCEPT_ONESHOT, next.autoAcceptOneShot)
            putBoolean(KEY_VIBRATION, next.vibrationCues)
            putBoolean(KEY_AUTO_TRIP, next.autoStartTripOnAccept)
            putBoolean(KEY_PIP, next.watchingPip)
        }
        _state.value = next
    }

    private fun load(): Settings {
        val d = Settings.DEFAULT
        return Settings(
            gasPricePerGallon = prefs.getFloat(KEY_GAS, d.gasPricePerGallon.toFloat()).toDouble(),
            mpg = prefs.getFloat(KEY_MPG, d.mpg.toFloat()).toDouble(),
            vehicleCostPerMile = prefs.getFloat(KEY_VEHICLE, d.vehicleCostPerMile.toFloat()).toDouble(),
            defaultExtraShoppingMinutes = prefs.getInt(KEY_EXTRA, d.defaultExtraShoppingMinutes),
            defaultRoundTrip = prefs.getBoolean(KEY_RT, d.defaultRoundTrip),
            avgSpeedMph = prefs.getFloat(KEY_AVG_SPEED, d.avgSpeedMph.toFloat()).toDouble(),
            minPerDropOff = prefs.getFloat(KEY_MIN_PER_DROP, d.minPerDropOff.toFloat()).toDouble(),
            storeLatitude = prefs.getFloat(KEY_STORE_LAT, d.storeLatitude.toFloat()).toDouble(),
            storeLongitude = prefs.getFloat(KEY_STORE_LON, d.storeLongitude.toFloat()).toDouble(),
            ruralRoadFactor = prefs.getFloat(KEY_ROAD_FACTOR, d.ruralRoadFactor.toFloat()).toDouble(),
            returnMilesBest = prefs.getFloat(KEY_RETURN_BEST, d.returnMilesBest.toFloat()).toDouble(),
            returnMilesNormal = prefs.getFloat(KEY_RETURN_NORMAL, d.returnMilesNormal.toFloat()).toDouble(),
            returnMilesWorst = prefs.getFloat(KEY_RETURN_WORST, d.returnMilesWorst.toFloat()).toDouble(),
            acceptProfitPerHour = prefs.getFloat(KEY_ACCEPT_PPH, d.acceptProfitPerHour.toFloat()).toDouble(),
            maybeProfitPerHour = prefs.getFloat(KEY_MAYBE_PPH, d.maybeProfitPerHour.toFloat()).toDouble(),
            minAbsoluteProfitAccept = prefs.getFloat(KEY_MIN_PROFIT, d.minAbsoluteProfitAccept.toFloat()).toDouble(),
            maxStopPenalty = prefs.getInt(KEY_MAX_STOP_PENALTY, d.maxStopPenalty),
            maxDropOffs = prefs.getInt(KEY_MAX_DROPOFFS, d.maxDropOffs),
            taxReserveEnabled = prefs.getBoolean(KEY_TAX_ON, d.taxReserveEnabled),
            taxReservePercent = prefs.getFloat(KEY_TAX_PCT, d.taxReservePercent.toFloat()).toDouble(),
            useLearnedCalibration = prefs.getBoolean(KEY_LEARNED, d.useLearnedCalibration),
            autoCaptureEnabled = prefs.getBoolean(KEY_AUTOCAPTURE, d.autoCaptureEnabled),
            backgroundAlertsEnabled = prefs.getBoolean(KEY_BG_ALERTS, d.backgroundAlertsEnabled),
            autoOpenSpark = prefs.getBoolean(KEY_AUTO_OPEN, d.autoOpenSpark),
            autoAcceptEnabled = prefs.getBoolean(KEY_AUTO_ACCEPT, d.autoAcceptEnabled),
            autoAcceptOneShot = prefs.getBoolean(KEY_AUTO_ACCEPT_ONESHOT, d.autoAcceptOneShot),
            vibrationCues = prefs.getBoolean(KEY_VIBRATION, d.vibrationCues),
            autoStartTripOnAccept = prefs.getBoolean(KEY_AUTO_TRIP, d.autoStartTripOnAccept),
            watchingPip = prefs.getBoolean(KEY_PIP, d.watchingPip),
            gasOnlyMode = prefs.getBoolean(KEY_GAS_ONLY, d.gasOnlyMode),
        )
    }

    companion object {
        @Volatile private var INSTANCE: SettingsStore? = null
        fun get(context: Context): SettingsStore = INSTANCE ?: synchronized(this) {
            INSTANCE ?: SettingsStore(context).also { INSTANCE = it }
        }

        private const val KEY_GAS = "gas_price"
        private const val KEY_MPG = "mpg"
        private const val KEY_VEHICLE = "vehicle_cost"
        private const val KEY_EXTRA = "extra_shopping_min"
        private const val KEY_RT = "round_trip"
        private const val KEY_AVG_SPEED = "avg_speed_mph"
        private const val KEY_MIN_PER_DROP = "min_per_drop_off"
        private const val KEY_STORE_LAT = "store_latitude"
        private const val KEY_STORE_LON = "store_longitude"
        private const val KEY_ROAD_FACTOR = "rural_road_factor"
        private const val KEY_RETURN_BEST = "return_miles_best"
        private const val KEY_RETURN_NORMAL = "return_miles_normal"
        private const val KEY_RETURN_WORST = "return_miles_worst"
        private const val KEY_ACCEPT_PPH = "accept_profit_per_hour"
        private const val KEY_MAYBE_PPH = "maybe_profit_per_hour"
        private const val KEY_MIN_PROFIT = "min_absolute_profit_accept"
        private const val KEY_MAX_STOP_PENALTY = "max_stop_penalty"
        private const val KEY_MAX_DROPOFFS = "max_drop_offs"
        private const val KEY_TAX_ON = "tax_reserve_enabled"
        private const val KEY_TAX_PCT = "tax_reserve_percent"
        private const val KEY_LEARNED = "learned_calibration"
        private const val KEY_AUTOCAPTURE = "auto_capture_enabled"
        private const val KEY_BG_ALERTS = "bg_alerts_enabled"
        private const val KEY_AUTO_OPEN = "auto_open_spark"
        private const val KEY_AUTO_ACCEPT = "auto_accept_enabled"
        private const val KEY_AUTO_ACCEPT_ONESHOT = "auto_accept_oneshot"
        private const val KEY_VIBRATION = "vibration_cues"
        private const val KEY_AUTO_TRIP = "auto_start_trip"
        private const val KEY_PIP = "watching_pip"
        private const val KEY_GAS_ONLY = "gas_only_mode"
    }
}
