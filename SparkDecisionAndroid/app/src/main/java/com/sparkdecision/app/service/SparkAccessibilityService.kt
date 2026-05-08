package com.sparkdecision.app.service

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.ActiveTripStore
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.CapturedOffer
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Decision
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
 * Reads pay/miles/minutes/stops/order-type out of the Spark Driver offer screen as soon as it
 * appears, runs the same scoring as the manual flow, posts a heads-up verdict notification,
 * and persists the capture. Optionally also auto-taps Spark's ACCEPT button or auto-starts a
 * Trip — controlled by user toggles in Settings.
 *
 * Read-only by default. Auto-accept and auto-start-trip are opt-in.
 */
class SparkAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var lastParseAt = 0L
    @Volatile private var lastForegroundPackage: String? = null
    /** Most recent ACCEPT-rated capture, used by the accept-click handler to start a Trip. */
    @Volatile private var lastAcceptCapture: AcceptCapture? = null
    private lateinit var snooze: SnoozeStore

    private data class AcceptCapture(
        val offer: ParsedOffer,
        val score: Int,
        val capturedAt: Long,
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        snooze = SnoozeStore(applicationContext)
        OfferNotifier.ensureChannels(applicationContext)
        if (SettingsStore.get(applicationContext).current().watchingPip) {
            WatchingPip.show(applicationContext)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == packageName) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                handleClick(event)
                return
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> handleWindowState(pkg)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> { /* parse below */ }
            else -> return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastParseAt < DEBOUNCE_MS) return
        val root = rootInActiveWindow ?: return

        scope.launch {
            try {
                val offers = OfferAccessibilityParser.parse(root)
                if (offers.isEmpty()) return@launch
                lastParseAt = SystemClock.elapsedRealtime()

                val ctx = applicationContext
                val store = SettingsStore.get(ctx)
                val settings = store.current()
                if (!settings.autoCaptureEnabled) return@launch

                val dao = AppDatabase.get(ctx).capturedOfferDao()
                offers.forEach { offer -> handleOffer(offer, store, dao) }

                // Auto-accept only on single-offer screens — multi-offer screens require
                // explicit user choice. Safety rail: a wrong auto-accept costs real time + gas.
                if (settings.autoAcceptEnabled && offers.size == 1) {
                    maybeAutoAccept(root, offers.single(), settings, store)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Parse failed", t)
            }
        }
    }

    private fun handleClick(event: AccessibilityEvent) {
        val text = (event.text?.joinToString(" ").orEmpty() + " " +
            event.contentDescription?.toString().orEmpty()).lowercase()
        val isAccept = "accept" in text
        val isReject = "reject" in text
        if (!isAccept && !isReject) return

        OfferNotifier.cancelAll(applicationContext)

        if (!isAccept) return
        val ctx = applicationContext
        val settings = SettingsStore.get(ctx).current()
        if (!settings.autoStartTripOnAccept) return
        val cap = lastAcceptCapture ?: return
        // Stale captures (>2 min) probably aren't related to this accept tap.
        if (System.currentTimeMillis() - cap.capturedAt > 2 * 60_000L) return

        val active = ActiveTrip(
            pay = cap.offer.pay ?: return,
            shownMiles = cap.offer.miles ?: 0.0,
            shownMinutes = cap.offer.minutes ?: 0,
            stops = cap.offer.stops ?: 1,
            orderType = cap.offer.orderType?.takeIf { it.isNotBlank() } ?: "Delivery",
            decisionScore = cap.score,
            startTimestamp = System.currentTimeMillis(),
            odometerStart = null,
        )
        ActiveTripStore(ctx).start(active)
        lastAcceptCapture = null
    }

    private fun handleWindowState(pkg: String) {
        val looksLikeSpark = pkg.contains("spark", ignoreCase = true) ||
            pkg.contains("walmart", ignoreCase = true)
        val priorWasSpark = lastForegroundPackage?.let {
            it.contains("spark", ignoreCase = true) || it.contains("walmart", ignoreCase = true)
        } == true

        // Inform the global tracker so the notification listener can skip its nudge when
        // Spark is *already* the foreground app — nudging is only useful when you're elsewhere.
        SparkPresenceTracker.setForegroundIsSpark(looksLikeSpark)

        if (!looksLikeSpark && priorWasSpark) {
            // User left Spark for another app. Mark this so the notification listener won't
            // auto-launch Spark right away.
            SparkPresenceTracker.markLeftSpark()
            OfferNotifier.cancelAll(applicationContext)
        }
        lastForegroundPackage = pkg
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
        val orderType = offer.orderType.orEmpty()

        val key = snooze.keyFor(pay, miles, stops, orderType)
        if (snooze.isActive(key)) return

        val isShopping = orderType.contains("Shopping", ignoreCase = true)
        val settings = store.current()

        val input = OfferInput(
            pay = pay,
            stops = stops,
            sparkMiles = miles,
            sparkMinutes = minutes,
            extraMinutes = if (isShopping) settings.defaultExtraShoppingMinutes else 0,
            orderType = orderType,
            shopping = isShopping,
            heavy = false,
            apartment = offer.rawText.contains("Apartment", ignoreCase = true),
            badWeather = false,
            roundTrip = settings.defaultRoundTrip,
        )
        val metrics = input.metrics(settings)
        val score = scoreBatch(input, metrics)

        if (score.decision == Decision.ACCEPT) {
            lastAcceptCapture = AcceptCapture(offer, score.score, System.currentTimeMillis())
        }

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

        snooze.mark(key, REPOST_SUPPRESS_MS)

        OfferNotifier.post(applicationContext, offer, metrics, score, snoozeKey = key)
    }

    private fun maybeAutoAccept(
        root: AccessibilityNodeInfo,
        offer: ParsedOffer,
        settings: com.sparkdecision.app.domain.Settings,
        store: SettingsStore,
    ) {
        val pay = offer.pay ?: return
        val miles = offer.miles ?: return
        val minutes = offer.minutes ?: return
        val isShopping = offer.orderType?.contains("Shopping", ignoreCase = true) == true
        val input = OfferInput(
            pay = pay, stops = offer.stops ?: 1,
            sparkMiles = miles, sparkMinutes = minutes,
            extraMinutes = if (isShopping) settings.defaultExtraShoppingMinutes else 0,
            orderType = offer.orderType.orEmpty(),
            shopping = isShopping,
            heavy = false,
            apartment = offer.rawText.contains("Apartment", ignoreCase = true),
            badWeather = false,
            roundTrip = settings.defaultRoundTrip,
        )
        val score = scoreBatch(input, input.metrics(settings))
        if (score.decision != Decision.ACCEPT) return

        val accepted = clickAccept(root)
        if (accepted) {
            Log.i(TAG, "Auto-accepted offer: \$${pay} / $miles mi / $minutes min")
            if (settings.autoAcceptOneShot) {
                store.update { it.copy(autoAcceptEnabled = false) }
            }
        }
    }

    private fun clickAccept(root: AccessibilityNodeInfo): Boolean {
        val acceptNodes = mutableListOf<AccessibilityNodeInfo>()
        collectByText(root, "accept", acceptNodes)
        for (node in acceptNodes) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            var current: AccessibilityNodeInfo? = node.parent
            var depth = 0
            while (current != null && depth < 6) {
                if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                current = current.parent
                depth++
            }
        }
        return false
    }

    private fun collectByText(
        node: AccessibilityNodeInfo,
        needle: String,
        out: MutableList<AccessibilityNodeInfo>,
    ) {
        val txt = (node.text?.toString().orEmpty() + " " +
            node.contentDescription?.toString().orEmpty()).lowercase()
        if (txt.contains(needle)) out += node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectByText(child, needle, out)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        WatchingPip.hide(applicationContext)
        scope.cancel()
    }

    companion object {
        private const val TAG = "SparkA11yService"
        private const val DEBOUNCE_MS = 350L
        private const val REPOST_SUPPRESS_MS = 90_000L
    }
}
