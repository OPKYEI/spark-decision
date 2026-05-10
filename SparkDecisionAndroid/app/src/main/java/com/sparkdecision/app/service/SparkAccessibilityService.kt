package com.sparkdecision.app.service

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.sparkdecision.app.data.ActiveTrip
import com.sparkdecision.app.data.ActiveTripStore
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.data.CapturedOffer
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.Calibration
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.metrics
import com.sparkdecision.app.domain.scoreBatch
import com.sparkdecision.app.domain.live.LiveVerdictCommand
import com.sparkdecision.app.domain.live.LiveVerdictEngine
import com.sparkdecision.app.domain.live.RankedLiveOffer
import com.sparkdecision.app.ocr.ParsedOffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reads pay/miles/minutes/stops/order-type out of the Spark Driver offer screen, scores each
 * offer, hands the ranked list to a pure [LiveVerdictEngine], and executes the resulting
 * [LiveVerdictCommand].
 *
 * v4.6 architecture:
 *
 *  - This service is the I/O shell: trailing debounce, accessibility-tree walking, scoring,
 *    notification posting, capture-row writing, and click handling.
 *  - All policy about *when* to post / keep / cancel lives in [LiveVerdictEngine] — pure
 *    Kotlin, no Android types, JVM-tested in `LiveVerdictEngineTest`.
 *
 * Bug fix vs v4.5: validity gate is back to `pay > 0 AND (miles > 0 OR minutes > 0)`, matching
 * the parser's contract. v4.5's stricter "all three positive" gate silently dropped any offer
 * where Spark presented pay+miles in one frame and minutes a frame later, which is why v4.5
 * stopped posting verdicts entirely on real devices.
 */
class SparkAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val engine = LiveVerdictEngine()

    /** Trailing-debounce parse — only the LAST event in a flurry actually parses. */
    @Volatile private var pendingParseJob: Job? = null

    /** Backstop: if no events arrive for STALE_GRACE_MS, fire one empty parse so the engine
     *  can hit its no-offer grace and decide to cancel. */
    @Volatile private var staleBackstopJob: Job? = null

    /** Foreground-leave debounce job (used by the bg-alert nudge logic, not the verdict). */
    @Volatile private var leaveDebounceJob: Job? = null

    @Volatile private var lastForegroundPackage: String? = null

    /** Most recent ACCEPT-rated capture, used by the click handler to start a Trip. */
    @Volatile private var lastAcceptCapture: AcceptCapture? = null

    /**
     * Last AccessibilityNodeInfo we saw rooted in the Spark package. Used as a fallback when
     * `rootInActiveWindow` returns null after a debounce delay (which the Android docs
     * confirm can happen during transitions). Stale-but-Spark is better than null.
     */
    @Volatile private var lastSparkEventSource: AccessibilityNodeInfo? = null

    private data class AcceptCapture(
        val offer: ParsedOffer,
        val score: Int,
        val capturedAt: Long,
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        OfferNotifier.ensureChannels(applicationContext)
        if (SettingsStore.get(applicationContext).current().watchingPip) {
            WatchingPip.show(applicationContext)
        }
    }

    // ---------- Event dispatch ------------------------------------------------------------

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == packageName) return

        if (isSparkPackage(pkg)) {
            // Any Spark event = Spark is foreground RIGHT NOW. Cancel any in-flight
            // leave-debounce so transient SystemUI overlays can't flip presence to false.
            SparkPresenceTracker.markSparkForeground()
            leaveDebounceJob?.cancel()
            leaveDebounceJob = null

            event.source?.let { lastSparkEventSource = it }

            // Field-debug logging — what Spark actually emits when the offer card appears.
            // This is what we'll grep for when diagnosing missing verdicts: "adb logcat -s SparkA11yService".
            Log.d(
                TAG,
                "spark-event type=${eventTypeName(event.eventType)} " +
                    "src.cls=${event.className?.toString().orEmpty()} " +
                    "txt='${event.text?.joinToString(" ").orEmpty().take(80)}'",
            )
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                handleClick(event)
                return
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                handleWindowState(pkg)
                // Eager-parse Spark window-state changes: a brand-new offer card may appear
                // and disappear faster than 350 ms in tight network conditions. Don't make
                // the user wait on the debounce for the FIRST event after Spark transitions.
                if (isSparkPackage(pkg)) {
                    scheduleEagerParse()
                } else {
                    scheduleDebouncedParse()
                }
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                scheduleDebouncedParse()
            }
            else -> return
        }
    }

    /**
     * Run a parse on the next coroutine tick — no debounce delay. Used when Spark transitions
     * (new activity / new dialog) and we want to capture any offer card that may be flashed
     * for under 350 ms before the regular debounce would fire.
     *
     * Subsequent CONTENT_CHANGED events from the same screen continue to use the regular
     * debounce, so we still get the "settled state" benefit for stable screens.
     */
    private fun scheduleEagerParse() {
        pendingParseJob?.cancel()
        pendingParseJob = scope.launch {
            try {
                runParseAndDispatch()
            } catch (t: Throwable) {
                Log.w(TAG, "eager parse failed", t)
            }
        }
        scheduleStaleBackstop()
    }

    private fun eventTypeName(t: Int): String = when (t) {
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "WINDOW_STATE_CHANGED"
        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "WINDOW_CONTENT_CHANGED"
        AccessibilityEvent.TYPE_WINDOWS_CHANGED -> "WINDOWS_CHANGED"
        AccessibilityEvent.TYPE_VIEW_CLICKED -> "VIEW_CLICKED"
        else -> "type=$t"
    }

    private fun scheduleDebouncedParse() {
        pendingParseJob?.cancel()
        pendingParseJob = scope.launch {
            delay(PARSE_DEBOUNCE_MS)
            try {
                runParseAndDispatch()
            } catch (t: Throwable) {
                Log.w(TAG, "parse failed", t)
            }
        }
        scheduleStaleBackstop()
    }

    /**
     * Backstop timer: if no further accessibility event arrives within STALE_GRACE_MS, run an
     * empty-offer pass so the engine can decide whether to cancel the live verdict. Without
     * this, the engine's no-offer grace only fires when an event happens to bring us to an
     * empty state — which usually does happen, but we keep this as a hard guarantee.
     */
    private fun scheduleStaleBackstop() {
        staleBackstopJob?.cancel()
        staleBackstopJob = scope.launch {
            delay(STALE_GRACE_MS + 200L)
            try {
                executeCommand(engine.onVisibleOffers(emptyList()))
            } catch (t: Throwable) {
                Log.w(TAG, "stale backstop failed", t)
            }
        }
    }

    private suspend fun runParseAndDispatch() {
        val ctx = applicationContext
        val store = SettingsStore.get(ctx)
        val settings = store.current()
        if (!settings.autoCaptureEnabled) {
            Log.d(TAG, "skip: auto-capture disabled")
            return
        }

        val root = acquireSparkRoot()
        if (root == null) {
            Log.d(TAG, "no Spark root — letting engine consider us in no-offer state")
            // The v4.6 silent-skip here meant the engine's no-offer grace never advanced when
            // rootInActiveWindow returned null in a flurry — verdicts could persist forever.
            // Tell the engine we see nothing right now, let its grace logic decide.
            executeCommand(engine.onVisibleOffers(emptyList()))
            return
        }

        val rootPkg = root.packageName?.toString().orEmpty()
        if (!isSparkPackage(rootPkg)) {
            executeCommand(engine.onVisibleOffers(emptyList()))
            return
        }

        val parsed = OfferAccessibilityParser.parse(root)
        if (parsed.isEmpty()) {
            // Loud log because this is the most common silent-failure mode: Spark IS the
            // foreground package and the offer card IS visible, but our parser found nothing
            // matching the "ACCEPT button + $ amount" anchor. Inspect the rawText snapshot
            // to see what Spark actually rendered.
            Log.w(
                TAG,
                "Spark root found but parser returned 0 cards — Spark UI may have changed " +
                    "or offer card is in a different window. rootCls=${root.className?.toString().orEmpty()}",
            )
        } else {
            Log.d(TAG, "parsed ${parsed.size} candidate offer(s) — first.raw='${parsed.first().rawText.take(120)}'")
        }

        val valid = parsed.filter { RankedLiveOffer.isValid(it) }
        if (parsed.isNotEmpty() && valid.isEmpty()) {
            Log.w(
                TAG,
                "parsed ${parsed.size} candidate(s) but ALL failed the validity gate — " +
                    "first parsed: pay=${parsed.first().pay} miles=${parsed.first().miles} " +
                    "minutes=${parsed.first().minutes}",
            )
        } else {
            Log.d(TAG, "valid ${valid.size} offer(s) after parser-contract filter")
        }

        val ranked = if (valid.isEmpty()) emptyList() else rankOffers(valid, settings)

        val cmd = engine.onVisibleOffers(ranked)
        Log.d(TAG, "engine cmd=${cmd::class.simpleName}")
        executeCommand(cmd)

        // Auto-accept fires only on a fresh single-offer screen.
        if (cmd is LiveVerdictCommand.PostOrUpdate &&
            cmd.isFreshScreen &&
            cmd.ranked.size == 1 &&
            settings.autoAcceptEnabled
        ) {
            val only = cmd.ranked.single()
            if (only.score.decision == Decision.ACCEPT) {
                maybeAutoAccept(root, only.offer, settings, store)
            }
        }
    }

    /**
     * Acquire the Spark accessibility-tree root with two fallbacks:
     *   1. `rootInActiveWindow` if it points at Spark (the happy path).
     *   2. `getWindows()`, looking for a window whose root is in the Spark package — covers
     *      the case where Spark's offer card is in a separate Window and the active window is
     *      a system overlay (shade peek, IME, etc.).
     *   3. The cached `lastSparkEventSource` (the most recent `event.source` from a Spark
     *      event) — covers the documented case where rootInActiveWindow returns null during
     *      transitions.
     *
     * Returns null only if no Spark-rooted node is reachable at all.
     */
    private suspend fun acquireSparkRoot(): AccessibilityNodeInfo? {
        // 1. rootInActiveWindow on the main thread.
        val active = withContext(Dispatchers.Main) { rootInActiveWindow }
        if (active != null && isSparkPackage(active.packageName?.toString().orEmpty())) {
            return active
        }

        // 2. Walk getWindows() looking for a Spark window.
        val fromWindows = withContext(Dispatchers.Main) {
            try {
                windows.firstOrNull { w ->
                    val pkg = w.root?.packageName?.toString().orEmpty()
                    isSparkPackage(pkg)
                }?.root
            } catch (_: Throwable) {
                null
            }
        }
        if (fromWindows != null) return fromWindows

        // 3. Cached source from the most recent Spark event.
        return lastSparkEventSource
    }

    private fun isSparkPackage(pkg: String): Boolean =
        pkg.contains("spark", ignoreCase = true) ||
            pkg.contains("walmart", ignoreCase = true)

    /**
     * Execute the engine's command on the Android side: post, keep, or cancel. Also writes
     * capture rows when the command says to, and refreshes our `lastAcceptCapture` for
     * trip-start handoff.
     */
    private fun executeCommand(cmd: LiveVerdictCommand) {
        val ctx = applicationContext
        when (cmd) {
            LiveVerdictCommand.Keep -> Unit

            is LiveVerdictCommand.PostOrUpdate -> {
                OfferNotifier.postLiveVerdict(
                    context = ctx,
                    ranked = cmd.ranked.map {
                        OfferNotifier.RankedItem(it.offer, it.metrics, it.score)
                    },
                    shouldAlert = cmd.isFreshScreen,
                    screenSignature = cmd.screenSignature,
                )
                if (cmd.captureThisScreen) {
                    insertCaptures(cmd.ranked)
                }
                updateLastAcceptCapture(cmd.ranked)
            }

            is LiveVerdictCommand.Cancel -> {
                Log.d(TAG, "cancel: ${cmd.reason}")
                OfferNotifier.cancelLiveVerdict(ctx)
            }
        }
    }

    // ---------- Offer ranking + capture writes -------------------------------------------

    private fun rankOffers(
        valid: List<ParsedOffer>,
        settings: com.sparkdecision.app.domain.Settings,
    ): List<RankedLiveOffer> {
        val calibration =
            if (settings.useLearnedCalibration) CalibrationStore.state.value else Calibration.NONE
        val computed = valid.map { offer ->
            val pay = offer.pay ?: 0.0
            val miles = offer.miles ?: 0.0
            val minutes = offer.minutes ?: 0
            val orderType = offer.orderType.orEmpty()
            val isShopping = orderType.contains("Shopping", ignoreCase = true)
            val input = OfferInput(
                pay = pay,
                stops = offer.stops ?: 1,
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
            val m = input.metrics(settings, calibration)
            val s = scoreBatch(input, m)
            RankedLiveOffer(offer, m, s)
        }
        return computed.sortedWith(
            compareByDescending<RankedLiveOffer> { it.score.score }
                .thenByDescending { it.metrics.payPerMile }
        )
    }

    private fun insertCaptures(ranked: List<RankedLiveOffer>) {
        scope.launch {
            val dao = AppDatabase.get(applicationContext).capturedOfferDao()
            val capturedAt = System.currentTimeMillis()
            for (item in ranked) {
                val pay = item.offer.pay ?: continue
                val captured = CapturedOffer(
                    capturedAt = capturedAt,
                    pay = pay,
                    stops = item.offer.stops ?: 1,
                    sparkMiles = item.offer.miles ?: 0.0,
                    sparkMinutes = item.offer.minutes ?: 0,
                    orderType = item.offer.orderType.orEmpty(),
                    apartment = item.offer.rawText.contains("Apartment", ignoreCase = true),
                    rawText = item.offer.rawText,
                    decisionRaw = item.score.decision.name,
                    score = item.score.score,
                    payPerMile = item.metrics.payPerMile,
                    payPerHour = item.metrics.payPerHour,
                    cashAfterGas = item.metrics.cashAfterGas,
                    profitAfterVehicleCost = item.metrics.conservativeProfit,
                )
                runCatching { dao.insert(captured) }
            }
            Log.d(TAG, "inserted ${ranked.size} capture(s)")
        }
    }

    private fun updateLastAcceptCapture(ranked: List<RankedLiveOffer>) {
        ranked.firstOrNull { it.score.decision == Decision.ACCEPT }?.let { item ->
            lastAcceptCapture =
                AcceptCapture(item.offer, item.score.score, System.currentTimeMillis())
        }
    }

    // ---------- Click handling -----------------------------------------------------------

    private fun handleClick(event: AccessibilityEvent) {
        val text = (event.text?.joinToString(" ").orEmpty() + " " +
            event.contentDescription?.toString().orEmpty()).lowercase()
        val isAccept = "accept" in text
        val isReject = "reject" in text
        if (!isAccept && !isReject) return

        Log.d(TAG, "user click in Spark: accept=$isAccept reject=$isReject")
        executeCommand(engine.onUserAcceptedOrRejected())

        if (!isAccept) return
        val ctx = applicationContext
        val settings = SettingsStore.get(ctx).current()
        if (!settings.autoStartTripOnAccept) return
        val cap = lastAcceptCapture ?: return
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

    // ---------- Window-state tracking (used by the bg-alert nudge logic only) -----------

    private fun handleWindowState(pkg: String) {
        val looksLikeSpark = isSparkPackage(pkg)

        if (looksLikeSpark) {
            // Cancellation + foreground mark is already done in onAccessibilityEvent for any
            // Spark event of any type; this is just a defensive double-set.
            SparkPresenceTracker.markSparkForeground()
            leaveDebounceJob?.cancel()
            leaveDebounceJob = null
        } else if (lastForegroundPackage?.let { isSparkPackage(it) } == true) {
            // We left Spark for some other package. Don't flip presence yet — a transient
            // overlay (notification shade, IME, peek window) will fire a Spark event again
            // within milliseconds and cancel this job. Only confirmed-leave (no Spark events
            // for LEAVE_DEBOUNCE_MS) actually marks the user as having left.
            leaveDebounceJob?.cancel()
            leaveDebounceJob = scope.launch {
                delay(LEAVE_DEBOUNCE_MS)
                Log.d(TAG, "leave-debounce confirmed: user left Spark")
                SparkPresenceTracker.markLeftSpark()
            }
        }
        lastForegroundPackage = pkg
    }

    // ---------- Auto-accept --------------------------------------------------------------

    private fun maybeAutoAccept(
        root: AccessibilityNodeInfo,
        offer: ParsedOffer,
        settings: com.sparkdecision.app.domain.Settings,
        store: SettingsStore,
    ) {
        val pay = offer.pay ?: return
        val miles = offer.miles ?: 0.0
        val minutes = offer.minutes ?: 0
        if (miles <= 0.0 && minutes <= 0) return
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
        val calibration =
            if (settings.useLearnedCalibration) CalibrationStore.state.value else Calibration.NONE
        val score = scoreBatch(input, input.metrics(settings, calibration))
        if (score.decision != Decision.ACCEPT) return

        if (clickAccept(root)) {
            Log.i(TAG, "auto-accepted: \$${pay} / $miles mi / $minutes min")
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

    // ---------- Lifecycle ----------------------------------------------------------------

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        WatchingPip.hide(applicationContext)
        scope.cancel()
    }

    companion object {
        private const val TAG = "SparkA11yService"

        private const val PARSE_DEBOUNCE_MS = 350L
        private const val STALE_GRACE_MS = LiveVerdictEngine.DEFAULT_NO_OFFER_GRACE_MS
        private const val LEAVE_DEBOUNCE_MS = 2_000L
    }
}
