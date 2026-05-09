package com.sparkdecision.app.service

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.CapturedOffer
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.metrics
import com.sparkdecision.app.domain.scoreBatch
import com.sparkdecision.app.ocr.ParsedOffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * v3.0-autocapture-initial — minimum viable accessibility-driven offer capture.
 *
 * Reads pay/miles/minutes/stops/order-type out of Spark's offer screen, scores it, posts a
 * heads-up verdict notification, and persists the capture. Read-only.
 *
 * Known issue (preserved in this baseline): the in-process signature dedupe lasts 30 s and
 * lives only in memory. When the parser produces a slightly different minute value across
 * re-renders, the signature changes and a duplicate notification fires. Fixed in v4.1+.
 */
class SparkAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var lastParseAt = 0L
    @Volatile private var lastSignature: String? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> { /* parse below */ }
            else -> return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastParseAt < DEBOUNCE_MS) return

        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == packageName) return

        val root = rootInActiveWindow ?: return

        scope.launch {
            try {
                val offers = OfferAccessibilityParser.parse(root)
                if (offers.isEmpty()) return@launch
                lastParseAt = SystemClock.elapsedRealtime()

                val ctx = applicationContext
                val store = SettingsStore.get(ctx)
                if (!store.current().autoCaptureEnabled) return@launch

                val dao = AppDatabase.get(ctx).capturedOfferDao()

                offers.forEach { offer -> handleOffer(offer, store, dao) }
            } catch (t: Throwable) {
                Log.w(TAG, "Parse failed", t)
            }
        }
    }

    private suspend fun handleOffer(
        offer: ParsedOffer,
        store: SettingsStore,
        dao: com.sparkdecision.app.data.CapturedOfferDao,
    ) {
        val pay = offer.pay ?: return
        val miles = offer.miles ?: return
        val minutes = offer.minutes ?: return
        val stops = offer.stops ?: 1

        val signature = "${"%.2f".format(pay)}|${"%.1f".format(miles)}|$minutes|$stops"
        if (signature == lastSignature) return
        lastSignature = signature
        scope.launch {
            kotlinx.coroutines.delay(SIGNATURE_RESET_MS)
            if (lastSignature == signature) lastSignature = null
        }

        val isShopping = offer.orderType?.contains("Shopping", ignoreCase = true) == true
        val settings = store.current()

        val input = OfferInput(
            pay = pay,
            stops = stops,
            sparkMiles = miles,
            sparkMinutes = minutes,
            extraMinutes = if (isShopping) settings.defaultExtraShoppingMinutes else 0,
            orderType = offer.orderType.orEmpty(),
            shopping = isShopping,
            heavy = false,
            apartment = offer.rawText.contains("Apartment", ignoreCase = true),
            badWeather = false,
            roundTrip = settings.defaultRoundTrip,
        )
        val metrics = input.metrics(settings)
        val score = scoreBatch(input, metrics)

        val captured = CapturedOffer(
            capturedAt = System.currentTimeMillis(),
            pay = input.pay,
            stops = input.stops,
            sparkMiles = input.sparkMiles,
            sparkMinutes = input.sparkMinutes,
            orderType = input.orderType,
            apartment = input.apartment,
            rawText = offer.rawText,
            decisionRaw = score.decision.name,
            score = score.score,
            payPerMile = metrics.payPerMile,
            payPerHour = metrics.payPerHour,
            cashAfterGas = metrics.cashAfterGas,
            profitAfterVehicleCost = metrics.conservativeProfit,
        )
        runCatching { dao.insert(captured) }

        OfferNotifier.post(applicationContext, offer, metrics, score)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    companion object {
        private const val TAG = "SparkA11yService"
        private const val DEBOUNCE_MS = 350L
        private const val SIGNATURE_RESET_MS = 30_000L
    }
}
