package com.sparkdecision.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.sparkdecision.app.data.ActiveTripStore
import com.sparkdecision.app.domain.live.UiNode
import com.sparkdecision.app.domain.live.OfferScanner
import com.sparkdecision.app.domain.live.OfferBoard
import com.sparkdecision.app.domain.acceptAtPay
import com.sparkdecision.app.domain.Decision
import com.sparkdecision.app.data.ResolvedReturn
import com.sparkdecision.app.data.AreaCoords
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.CalibrationStore
import com.sparkdecision.app.data.CapturedOffer
import com.sparkdecision.app.data.ReturnDistanceResolver
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.BumpDetector
import com.sparkdecision.app.domain.Calibration
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.Settings
import com.sparkdecision.app.domain.live.LiveVerdictCommand
import com.sparkdecision.app.domain.live.LiveVerdictEngine
import com.sparkdecision.app.domain.live.RankedLiveOffer
import com.sparkdecision.app.domain.metrics
import com.sparkdecision.app.domain.scoreOffer
import com.sparkdecision.app.ocr.ParsedOffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Read-only accessibility service. Parses Spark's offer screen, scores each offer,
 * posts a heads-up verdict notification, persists the capture. No click injection.
 *
 * v4 changes:
 *   - Uses unified [scoreOffer] (profit/hr as master metric).
 *   - No extraMinutes added — Spark's card already includes shop+delivery time.
 *   - Return leg resolved via [ReturnDistanceResolver].
 *   - [LiveVerdictEngine] drives notification lifecycle: grace period, multi-offer dedup,
 *     cancel on accept/leave-Spark, capture dedup across screen re-renders.
 *   - [SnoozeStore.isActive] checked before posting — "Got it" on a verdict silences that
 *     exact offer for 5 minutes.
 *   - [WatchingPip] raised on connect (if enabled in Settings) to anchor process priority.
 *   - Node tree diagnostic: long-press version string in Settings → arms dump flag →
 *     next offer screen writes the full tree to a file for Section 0 analysis.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SparkAccessibilityService : AccessibilityService() {

    // One thread: the engine, board and capture map below are not thread-safe.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val board = OfferBoard()
    /** Offer signature → (capture row id, inserted at), so each offer is stored once. */
    private val captured = mutableMapOf<String, Pair<Long, Long>>()
    private val scanQueued = AtomicBoolean(false)
    private var shown: List<Pair<RankedLiveOffer, Long>> = emptyList()
    private var tapped: Pair<ParsedOffer, Long>? = null
    private var lastAutoDumpAt = 0L
    private val returnResolver by lazy { ReturnDistanceResolver(this) }
    private val engine = LiveVerdictEngine()
    @Volatile private var lastCaptureAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        scope.launch {
            SettingsStore.get(applicationContext).state.collect { settings ->
                if (settings.watchingPip) WatchingPip.show(applicationContext)
                else WatchingPip.hide(applicationContext)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (!isSparkPackage(pkg)) return

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) rememberTappedOffer(event.source)

        // Trailing debounce: every burst of events ends in a scan of the finished screen.
        // (The old leading-edge debounce dropped the last update, often the remaining cards.)
        if (!scanQueued.compareAndSet(false, true)) return
        scope.launch {
            delay(DEBOUNCE_MS)
            scanQueued.set(false)
            try {
                scanScreen()
            } catch (t: CancellationException) {
                throw t
            } catch (t: Throwable) {
                Log.w(TAG, "Parse failed", t)
            }
        }
    }

    /** Roots of every Spark window, including pop-ups such as targeted offers. */
    private fun sparkRoots(): List<AccessibilityNodeInfo> {
        val roots = windows.orEmpty().mapNotNull { it.root }.toMutableList()
        rootInActiveWindow?.let { active -> if (roots.none { it.windowId == active.windowId }) roots += active }
        return roots.filter { isSparkPackage(it.packageName?.toString().orEmpty()) }
    }

    private suspend fun scanScreen() {
        val roots = sparkRoots()
        if (roots.isEmpty()) return

        if (nodeDumpArmed.compareAndSet(true, false)) dumpNodeTree(roots.first(), "armed_dump")

        val ctx = applicationContext
        val settings = SettingsStore.get(ctx).current()
        if (!settings.autoCaptureEnabled) return

        val screen = UiNode(children = roots.map { snapshot(it) })
        val areas = AreaCoords.load(ctx).values.map { it.displayName }
        val visible = OfferScanner.scan(screen, areas)
        if (visible.isNotEmpty()) {
            processOffers(board.update(visible), settings, ctx)
            return
        }

        maybeAutoDump(roots.first(), screen)
        if (handleAccepted(ctx, screen)) return
        if (engine.onVisibleOffers(emptyList()) is LiveVerdictCommand.Cancel) {
            OfferNotifier.cancelVerdict(ctx)
            board.clear()
        }
    }

    private fun snapshot(node: AccessibilityNodeInfo, depth: Int = 0): UiNode = UiNode(
        text = node.text?.toString().orEmpty(),
        desc = node.contentDescription?.toString().orEmpty(),
        children = if (depth >= MAX_DEPTH) emptyList() else
            (0 until node.childCount).mapNotNull { i -> node.getChild(i)?.let { snapshot(it, depth + 1) } },
    )

    /** Which card's Accept button was pressed, if Spark reports the click. */
    private fun rememberTappedOffer(source: AccessibilityNodeInfo?) {
        var node = source ?: return
        if (!OfferScanner.hasAcceptButton(snapshot(node))) return
        repeat(8) {
            val offers = OfferScanner.scan(snapshot(node))
            if (offers.size == 1) {
                val offer = offers.first()
                scope.launch { tapped = offer to System.currentTimeMillis() }
                return
            }
            if (offers.size > 1) return
            node = node.parent ?: return
        }
    }

    /** A screen we could not read is the evidence needed to fix it, so keep a copy. */
    private fun maybeAutoDump(root: AccessibilityNodeInfo, screen: UiNode) {
        val now = System.currentTimeMillis()
        if (now - lastAutoDumpAt < AUTO_DUMP_GAP_MS) return
        if (!OfferScanner.looksLikeOfferScreen(screen) || !OfferScanner.hasAcceptButton(screen)) return
        lastAutoDumpAt = now
        dumpNodeTree(root, "unread_offer")
    }

    private suspend fun processOffers(
        offers: List<ParsedOffer>,
        settings: Settings,
        ctx: Context,
    ) {
        val calibration: Calibration = if (settings.useLearnedCalibration)
            CalibrationStore.state.value
        else
            Calibration.NONE

        val ranked: List<RankedLiveOffer> = offers
            .filter { RankedLiveOffer.isValid(it) }
            // Reject obviously corrupt parses: minutes absurdly low for the distance shown
            .filter { o -> (o.minutes ?: 0) >= 5 || (o.miles ?: 0.0) < 2.0 }
            .map { offer ->
                val resolvedReturn = runCatching {
                    returnResolver.resolve(offer.destinationArea, settings)
                }.getOrNull()
                val input = inputFor(offer, settings, resolvedReturn)
                val offerMetrics = input.metrics(settings, calibration)
                RankedLiveOffer(offer, offerMetrics, scoreOffer(input, offerMetrics, settings))
            }
            .sortedWith(
                compareBy<RankedLiveOffer> { it.score.decision.ordinal }
                    .thenByDescending { if (settings.gasOnlyMode) it.metrics.profitPerHourGasOnly else it.metrics.profitPerHour },
            )

        val cmd = engine.onVisibleOffers(ranked)
        if (cmd !is LiveVerdictCommand.PostOrUpdate) {
            if (cmd is LiveVerdictCommand.Cancel) OfferNotifier.cancelVerdict(ctx)
            return
        }
        val best = cmd.ranked.first()
        val bestKey = best.signature
        // "Got it" on a previous verdict silences this exact offer for 5 minutes
        if (SnoozeStore(ctx).isActive(bestKey)) return

        val dao = AppDatabase.get(ctx).capturedOfferDao()
        // Query BEFORE inserting so the current offer isn't matched against itself
        val bumpChip = runCatching {
            val history = dao.findRouteHistory(
                miles = best.offer.miles ?: 0.0,
                stops = best.offer.stops ?: 1,
                orderType = best.offer.orderType.orEmpty(),
                since = System.currentTimeMillis() - BUMP_LOOKBACK_MS,
            )
            BumpDetector.chip(best.offer.pay ?: 0.0, history.map { it.pay })
        }.getOrNull()

        val now = System.currentTimeMillis()
        captured.values.removeAll { now - it.second > CAPTURE_REPEAT_MS }
        var hasNewOffer = false
        val rows = cmd.ranked.map { r ->
            val id = captured[r.signature]?.first ?: run {
                hasNewOffer = true
                runCatching { dao.insert(captureOf(r, now)) }.getOrDefault(0L)
                    .also { captured[r.signature] = it to now }
            }
            r to id
        }
        shown = rows
        lastCaptureAt = SystemClock.elapsedRealtime()

                val targets = cmd.ranked.map { r ->
            if (r.score.decision == Decision.ACCEPT) null else {
                val resolved = runCatching { returnResolver.resolve(r.offer.destinationArea, settings) }.getOrNull()
                acceptAtPay(inputFor(r.offer, settings, resolved), settings, calibration)
            }
        }

        // An ACCEPT resting on a guessed drive back that fails if it is the full route back.
        val shaky = cmd.ranked.map { r ->
            r.score.decision == Decision.ACCEPT && r.metrics.returnSource != "measured" &&
                (r.offer.stops ?: 1) > 2 && r.offer.destinationArea == null &&
                inputFor(r.offer, settings, ResolvedReturn(r.offer.miles ?: 0.0, "worst")).let {
                    scoreOffer(it, it.metrics(settings, calibration), settings).decision != Decision.ACCEPT
                }
        }

        OfferNotifier.post(
            ctx, cmd.ranked, targets, shaky, bestKey, rows.first().second, bumpChip,
            gasOnlyMode = settings.gasOnlyMode, alert = hasNewOffer,
        )
    }

    private fun inputFor(offer: ParsedOffer, settings: Settings, resolved: ResolvedReturn?) = OfferInput(
        pay = offer.pay ?: 0.0,
        stops = offer.stops ?: 1,
        sparkMiles = offer.miles ?: 0.0,
        sparkMinutes = offer.minutes ?: 0,
        extraMinutes = 0,
        orderType = offer.orderType.orEmpty(),
        apartment = offer.rawText.contains("Apartment", ignoreCase = true),
        roundTrip = settings.defaultRoundTrip,
        resolvedReturnMiles = resolved?.miles,
        resolvedReturnSource = resolved?.source ?: "default",
    )

    private fun captureOf(r: RankedLiveOffer, now: Long) = CapturedOffer(
        capturedAt = now,
        pay = r.offer.pay ?: 0.0,
        stops = r.offer.stops ?: 1,
        sparkMiles = r.offer.miles ?: 0.0,
        sparkMinutes = r.offer.minutes ?: 0,
        orderType = r.offer.orderType.orEmpty(),
        apartment = r.offer.rawText.contains("Apartment", ignoreCase = true),
        rawText = r.offer.rawText,
        decisionRaw = r.score.decision.name,
        score = r.score.score,
        payPerMile = r.metrics.payPerMile,
        payPerHour = r.metrics.payPerHour,
        cashAfterGas = r.metrics.cashAfterGas,
        profitAfterVehicleCost = r.metrics.conservativeProfit,
    )

    /**
     * Post-accept screen handling. Only flags a capture as accepted when we know which one it
     * was (tapped card, or the only offer); before, a random one of several could be flagged.
     */
    private suspend fun handleAccepted(ctx: Context, screen: UiNode): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (lastCaptureAt == 0L || now - lastCaptureAt > ACCEPT_DETECT_GATE_MS) return false
        val text = screen.allText().lowercase()
        if (OfferScanner.hasAcceptButton(screen) || POST_ACCEPT_SIGNALS.none { it in text }) return false

        val tap = tapped?.takeIf { System.currentTimeMillis() - it.second < ACCEPT_DETECT_GATE_MS }?.first
        val known = if (tap != null) {
            shown.firstOrNull { it.first.offer.pay == tap.pay && it.first.offer.miles == tap.miles }
        } else {
            shown.singleOrNull()
        }
        val remind = known ?: shown.firstOrNull()

        lastCaptureAt = 0L
        engine.onUserAcceptedOrRejected()
        OfferNotifier.cancelVerdict(ctx)
        board.clear()
        tapped = null

        val dao = AppDatabase.get(ctx).capturedOfferDao()
        if (known != null) runCatching { dao.markAcceptedById(known.second) }
        if (remind != null && ActiveTripStore.get(ctx).state.value == null) {
            OfferNotifier.postTripReminder(ctx, captureOf(remind.first, System.currentTimeMillis()).copy(id = remind.second))
        }
        return true
    }

    // ── Section 0: node tree diagnostic ──────────────────────────────────────────────────

    private fun dumpNodeTree(root: AccessibilityNodeInfo?, label: String) {
        if (root == null) return
        val sb = StringBuilder()
        sb.appendLine("=== SPARK_TREE dump: $label @ ${SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())} ===")
        dumpNode(root, 0, sb)
        val output = sb.toString()
        output.chunked(3000).forEach { Log.d("SPARK_TREE", it) }
        try {
            val dir = File(applicationContext.getExternalFilesDir(null), "node_dumps").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val f = File(dir, "node_dump_${stamp}.txt")
            f.writeText(output)
            lastDumpFile = f
            // Screen text can include addresses, so keep only the newest few, on the phone.
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
            Log.d(TAG, "Node tree written to ${f.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to write node dump file", e)
        }
    }

    private fun dumpNode(node: AccessibilityNodeInfo?, depth: Int, sb: StringBuilder) {
        if (node == null) return
        val indent = "  ".repeat(depth)
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        sb.appendLine(
            "$indent[d=$depth] ${node.className}" +
            "\n${indent}  id=${node.viewIdResourceName}" +
            "\n${indent}  text=${node.text}" +
            "\n${indent}  desc=${node.contentDescription}" +
            "\n${indent}  bounds=$rect" +
            "\n${indent}  clickable=${node.isClickable} enabled=${node.isEnabled}"
        )
        for (i in 0 until node.childCount) {
            dumpNode(node.getChild(i), depth + 1, sb)
        }
    }

    private fun isSparkPackage(pkg: String): Boolean =
        !pkg.startsWith("com.sparkdecision") &&
            (pkg.contains("spark", ignoreCase = true) || pkg.contains("walmart", ignoreCase = true))

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        WatchingPip.hide(applicationContext)
    }

    companion object {
        private const val TAG = "SparkA11yService"
        private const val DEBOUNCE_MS = 300L
        private const val MAX_DEPTH = 40
        private const val CAPTURE_REPEAT_MS = 90_000L
        private const val AUTO_DUMP_GAP_MS = 10L * 60_000L
        private const val ACCEPT_DETECT_GATE_MS = 5L * 60_000L
        private const val BUMP_LOOKBACK_MS = 7L * 24 * 60 * 60_000L

        val nodeDumpArmed = AtomicBoolean(false)
        @Volatile var lastDumpFile: File? = null

        private val POST_ACCEPT_SIGNALS = listOf(
            "start trip", "pick up at", "heading to",
            "begin shopping", "begin shop", "navigate to",
        )
    }
}
