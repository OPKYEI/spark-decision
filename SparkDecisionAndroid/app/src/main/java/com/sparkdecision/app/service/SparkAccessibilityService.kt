package com.sparkdecision.app.service

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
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
import com.sparkdecision.app.domain.OfferMetrics
import com.sparkdecision.app.domain.ScoreResult
import com.sparkdecision.app.domain.metrics
import com.sparkdecision.app.domain.scoreBatch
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
 * Reads pay/miles/minutes/stops/order-type out of the Spark Driver offer screen, scores it,
 * and posts a single LIVE verdict notification (ID = LIVE_VERDICT_NOTIFICATION_ID) that
 * updates in place as the screen evolves.
 *
 * v4.5 architecture (live-verdict stability rewrite):
 *
 *   1. Trailing debounce (PARSE_DEBOUNCE_MS): every accessibility event cancels and
 *      reschedules a 350ms parse. Partial Spark renders never produce a notification —
 *      only the final settled state does.
 *
 *   2. Strong screen signature: each valid offer's signature is the SnoozeStore.keyFor
 *      output (cents + miles tenths + minutes + stops + type). Screen signature is the
 *      sorted list of those signatures joined by "/". Partial parser drift on the same
 *      screen produces the SAME signature, so we don't double-fire.
 *
 *   3. Single notification slot: OfferNotifier.LIVE_VERDICT_NOTIFICATION_ID. We always
 *      update that slot — never stack new ids.
 *
 *   4. Stale cancellation: if no parse with valid offers for STALE_GRACE_MS, the
 *      notification is cancelled and screen state cleared. Driven by a coroutine job
 *      rescheduled on every event.
 *
 *   5. Capture dedupe: rows are inserted ONLY when screenSignature changes from the last
 *      posted one. Repeated parses of the same screen don't bloat the Captures tab.
 *
 *   6. Window-state changes don't auto-cancel the verdict. The notification stays alive
 *      until the user taps Accept/Reject in Spark, taps Got it, or no valid offers are
 *      detected for STALE_GRACE_MS.
 */
class SparkAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ---------- Live offer state machine --------------------------------------------------

    /** Sorted "/"-joined offer signatures of the screen we last posted/updated for. */
    @Volatile private var lastPostedScreenSignature: String? = null

    /** elapsedRealtime() of the last parse pass that returned ≥ 1 valid offer. */
    @Volatile private var lastValidOffersSeenAt: Long = 0L

    /** The pending debounced parse — cancelled & rescheduled on each event. */
    @Volatile private var pendingParseJob: Job? = null

    /** Stale-grace-period cancellation timer — clears the notification if no valid parses. */
    @Volatile private var staleCancelJob: Job? = null

    /** elapsedRealtime() of the last capture row insert per signature, for 90s in-mem dedupe. */
    private val captureLastInsertAt = mutableMapOf<String, Long>()

    /** Most recent ACCEPT-rated capture, used by the click handler to start a Trip. */
    @Volatile private var lastAcceptCapture: AcceptCapture? = null

    /** Foreground-leave debounce job for the auto-launch grace period. */
    @Volatile private var leaveDebounceJob: Job? = null

    @Volatile private var lastForegroundPackage: String? = null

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

    // ---------- Event dispatch ------------------------------------------------------------

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == packageName) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                handleClick(event)
                return
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                handleWindowState(pkg)
                scheduleDebouncedParse()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                scheduleDebouncedParse()
            }
            else -> return
        }
    }

    /**
     * Each event cancels the pending parse and reschedules one PARSE_DEBOUNCE_MS later.
     * Effect: a flurry of content-changed events fires only the LAST parse. No partial
     * extractions, no double-posts.
     */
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
    }

    private suspend fun runParseAndDispatch() {
        val ctx = applicationContext
        val store = SettingsStore.get(ctx)
        val settings = store.current()
        if (!settings.autoCaptureEnabled) {
            Log.d(TAG, "skip: auto-capture disabled")
            return
        }

        val root = withContext(Dispatchers.Main) { rootInActiveWindow }
        if (root == null) {
            Log.d(TAG, "skip: no active window root")
            return
        }

        // Hard-skip if the active window isn't Spark/Walmart. Prevents parsing our own
        // Captures tab (which contains "$X.XX X.X mi X min" formatted text), the system
        // launcher, or any other foreground app.
        val rootPkg = root.packageName?.toString().orEmpty()
        val rootIsSpark = rootPkg.contains("spark", ignoreCase = true) ||
            rootPkg.contains("walmart", ignoreCase = true)
        if (!rootIsSpark) {
            Log.d(TAG, "skip: root pkg=$rootPkg is not Spark/Walmart")
            // Schedule the stale-cancel anyway — if Spark doesn't come back, the notification
            // should clear.
            scheduleStaleCancel()
            return
        }

        val parsed = OfferAccessibilityParser.parse(root)
        Log.d(TAG, "parsed ${parsed.size} candidate offer(s)")

        // Strict-validity filter — drops anything with non-positive pay/miles/minutes.
        val valid = parsed.filter { off ->
            val pay = off.pay
            val miles = off.miles
            val mins = off.minutes
            pay != null && pay > 0.0 &&
                miles != null && miles > 0.0 &&
                mins != null && mins > 0
        }
        Log.d(TAG, "valid ${valid.size} offer(s) after filter")

        if (valid.isEmpty()) {
            // Schedule (or extend) the stale-cancellation grace period. After STALE_GRACE_MS
            // with no valid parses, the notification clears.
            scheduleStaleCancel()
            return
        }

        lastValidOffersSeenAt = SystemClock.elapsedRealtime()
        scheduleStaleCancel()

        // Build ranked list (single or multi).
        val ranked = rankOffers(valid, settings)
        if (ranked.isEmpty()) return

        // Build screen signature from sorted strong-key signatures of all valid offers.
        val screenSig = buildScreenSignature(ranked)
        Log.d(TAG, "screenSig='$screenSig' lastPosted='${lastPostedScreenSignature.orEmpty()}'")

        if (screenSig == lastPostedScreenSignature) {
            // Same screen as last time — no change, no notify, no DB write, no buzz.
            Log.d(TAG, "skip: same screen signature")
            return
        }

        val isFreshScreen = lastPostedScreenSignature == null
        OfferNotifier.postLiveVerdict(
            context = ctx,
            ranked = ranked.map { OfferNotifier.RankedItem(it.first, it.second, it.third) },
            shouldAlert = isFreshScreen,
        )
        Log.d(
            TAG,
            "posted live verdict — fresh=$isFreshScreen, allReject=${ranked.all { it.third.decision == Decision.REJECT }}",
        )

        insertCapturesIfNew(ranked, screenSig)
        updateLastAcceptCapture(ranked)

        lastPostedScreenSignature = screenSig

        // Auto-accept fires only on truly new single-offer screens.
        if (settings.autoAcceptEnabled && ranked.size == 1 && isFreshScreen) {
            val (offer, _, score) = ranked.single()
            if (score.decision == Decision.ACCEPT) {
                maybeAutoAccept(root, offer, settings, store)
            }
        }
    }

    // ---------- Offer ranking + capture writes -------------------------------------------

    private fun rankOffers(
        valid: List<ParsedOffer>,
        settings: com.sparkdecision.app.domain.Settings,
    ): List<Triple<ParsedOffer, OfferMetrics, ScoreResult>> {
        val calibration =
            if (settings.useLearnedCalibration) CalibrationStore.state.value else Calibration.NONE
        val computed = valid.mapNotNull { offer ->
            val pay = offer.pay ?: return@mapNotNull null
            val miles = offer.miles ?: return@mapNotNull null
            val minutes = offer.minutes ?: return@mapNotNull null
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
            Triple(offer, m, s)
        }
        return computed.sortedWith(
            compareByDescending<Triple<ParsedOffer, OfferMetrics, ScoreResult>> { it.third.score }
                .thenByDescending { it.second.payPerMile }
        )
    }

    /** "/"-joined sorted strong signatures of every offer on the screen. */
    private fun buildScreenSignature(
        ranked: List<Triple<ParsedOffer, OfferMetrics, ScoreResult>>,
    ): String {
        return ranked.map { (offer, _, _) ->
            snooze.keyFor(
                pay = offer.pay ?: 0.0,
                miles = offer.miles ?: 0.0,
                minutes = offer.minutes ?: 0,
                stops = offer.stops ?: 1,
                orderType = offer.orderType.orEmpty(),
            )
        }.sorted().joinToString("/")
    }

    private suspend fun insertCapturesIfNew(
        ranked: List<Triple<ParsedOffer, OfferMetrics, ScoreResult>>,
        screenSig: String,
    ) {
        val now = SystemClock.elapsedRealtime()
        val lastInsert = synchronized(captureLastInsertAt) { captureLastInsertAt[screenSig] }
        if (lastInsert != null && now - lastInsert < CAPTURE_DEDUPE_MS) {
            Log.d(TAG, "skip captures: same screenSig captured ${(now - lastInsert) / 1000}s ago")
            return
        }
        synchronized(captureLastInsertAt) {
            captureLastInsertAt[screenSig] = now
            val cutoff = now - CAPTURE_DEDUPE_MS
            captureLastInsertAt.entries.removeAll { it.value < cutoff && it.key != screenSig }
        }

        val dao = AppDatabase.get(applicationContext).capturedOfferDao()
        val capturedAt = System.currentTimeMillis()
        for ((offer, m, s) in ranked) {
            val captured = CapturedOffer(
                capturedAt = capturedAt,
                pay = offer.pay ?: continue,
                stops = offer.stops ?: 1,
                sparkMiles = offer.miles ?: 0.0,
                sparkMinutes = offer.minutes ?: 0,
                orderType = offer.orderType.orEmpty(),
                apartment = offer.rawText.contains("Apartment", ignoreCase = true),
                rawText = offer.rawText,
                decisionRaw = s.decision.name,
                score = s.score,
                payPerMile = m.payPerMile,
                payPerHour = m.payPerHour,
                cashAfterGas = m.cashAfterGas,
                profitAfterVehicleCost = m.conservativeProfit,
            )
            runCatching { dao.insert(captured) }
        }
        Log.d(TAG, "inserted ${ranked.size} capture(s) for new screenSig")
    }

    private fun updateLastAcceptCapture(
        ranked: List<Triple<ParsedOffer, OfferMetrics, ScoreResult>>,
    ) {
        ranked.firstOrNull { it.third.decision == Decision.ACCEPT }?.let { (offer, _, score) ->
            lastAcceptCapture = AcceptCapture(offer, score.score, System.currentTimeMillis())
        }
    }

    // ---------- Stale cancellation -------------------------------------------------------

    private fun scheduleStaleCancel() {
        staleCancelJob?.cancel()
        staleCancelJob = scope.launch {
            delay(STALE_GRACE_MS)
            if (lastPostedScreenSignature != null) {
                Log.d(TAG, "stale cancel: no valid offers for ${STALE_GRACE_MS}ms")
                OfferNotifier.cancelLiveVerdict(applicationContext)
                lastPostedScreenSignature = null
            }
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
        OfferNotifier.cancelLiveVerdict(applicationContext)
        lastPostedScreenSignature = null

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
        val looksLikeSpark = pkg.contains("spark", ignoreCase = true) ||
            pkg.contains("walmart", ignoreCase = true)

        SparkPresenceTracker.setForegroundIsSpark(looksLikeSpark)

        // We intentionally do NOT cancel the live verdict here. SystemUI overlays,
        // notification shade pulldowns, app switcher peeks all fire WINDOW_STATE_CHANGED
        // events — cancelling on those killed the verdict prematurely. The verdict is
        // cancelled only via accept/reject click, "Got it", or stale-grace expiry.
        if (looksLikeSpark) {
            leaveDebounceJob?.cancel()
            leaveDebounceJob = null
        } else if (lastForegroundPackage?.let {
                it.contains("spark", ignoreCase = true) || it.contains("walmart", ignoreCase = true)
            } == true) {
            leaveDebounceJob?.cancel()
            leaveDebounceJob = scope.launch {
                delay(LEAVE_DEBOUNCE_MS)
                if (!SparkPresenceTracker.isSparkInForeground()) {
                    SparkPresenceTracker.markLeftSpark()
                    // Verdict cancellation is owned by stale-cancel + user-action paths.
                }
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
        val calibration =
            if (settings.useLearnedCalibration) CalibrationStore.state.value else Calibration.NONE
        val score = scoreBatch(input, input.metrics(settings, calibration))
        if (score.decision != Decision.ACCEPT) return

        val accepted = clickAccept(root)
        if (accepted) {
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

        /** Trailing debounce for parse — only the last event in a flurry actually parses. */
        private const val PARSE_DEBOUNCE_MS = 350L

        /**
         * After this long with no parse returning valid offers, cancel the live verdict.
         * 1500 ms = ~3× the debounce, comfortably longer than any normal parse cycle so
         * we don't false-cancel mid-render.
         */
        private const val STALE_GRACE_MS = 1500L

        /** Per-screenSignature capture-row dedupe window. */
        private const val CAPTURE_DEDUPE_MS = 90_000L

        /** Foreground-leave grace (used by the bg-alert nudge logic, not the verdict). */
        private const val LEAVE_DEBOUNCE_MS = 2_000L
    }
}
