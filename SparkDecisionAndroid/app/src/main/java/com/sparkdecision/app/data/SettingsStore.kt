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
            putFloat(KEY_GAS, next.gasPricePerGallon.toFloat())
            putFloat(KEY_MPG, next.mpg.toFloat())
            putFloat(KEY_VEHICLE, next.vehicleCostPerMile.toFloat())
            putInt(KEY_EXTRA, next.defaultExtraShoppingMinutes)
            putBoolean(KEY_RT, next.defaultRoundTrip)
            putBoolean(KEY_TAX_ON, next.taxReserveEnabled)
            putFloat(KEY_TAX_PCT, next.taxReservePercent.toFloat())
            putBoolean(KEY_LEARNED, next.useLearnedCalibration)
            putBoolean(KEY_AUTOCAPTURE, next.autoCaptureEnabled)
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
            taxReserveEnabled = prefs.getBoolean(KEY_TAX_ON, d.taxReserveEnabled),
            taxReservePercent = prefs.getFloat(KEY_TAX_PCT, d.taxReservePercent.toFloat()).toDouble(),
            useLearnedCalibration = prefs.getBoolean(KEY_LEARNED, d.useLearnedCalibration),
            autoCaptureEnabled = prefs.getBoolean(KEY_AUTOCAPTURE, d.autoCaptureEnabled),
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
        private const val KEY_TAX_ON = "tax_reserve_enabled"
        private const val KEY_TAX_PCT = "tax_reserve_percent"
        private const val KEY_LEARNED = "learned_calibration"
        private const val KEY_AUTOCAPTURE = "auto_capture_enabled"
    }
}
