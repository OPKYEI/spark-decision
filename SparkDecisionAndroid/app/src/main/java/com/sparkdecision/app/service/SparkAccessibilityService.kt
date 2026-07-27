package com.sparkdecision.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.sparkdecision.app.data.ActiveTripStore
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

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
class SparkAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val returnResolver by lazy { ReturnDistanceResolver(this) }
    private val engine = LiveVerdictEngine()
    @Volatile private var lastParseAt = 0L
    @Volatile private var lastCaptureAt = 0L
    @Volatile private var lastPostedDedupKey: String? = null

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
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> { /* parse below */ }
            else -> return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastParseAt < DEBOUNCE_MS) return

        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == packageName) return
        if (!isSparkPackage(pkg)) return

        val root = rootInActiveWindow ?: return
        val rootPkg = root.packageName?.toString().orEmpty()
        if (!isSparkPackage(rootPkg)) return

        scope.launch {
            try {
                if (nodeDumpArmed.compareAndSet(true, false)) {
                    dumpNodeTree(root, "armed_dump")
                }

                val ctx = applicationContext
                val settings = SettingsStore.get(ctx).current()
                if (!settings.autoCaptureEnabled) return@launch

                lastParseAt = SystemClock.elapsedRealtime()

                val offers = OfferAccessibilityParser.parse(root)
                if (offers.isNotEmpty()) {
                    processVisibleOffers(offers, settings, ctx)
                } else {
                    maybeAutoFlagAcceptedFromPostAcceptScreen(ctx, root)
                    val cmd = engine.onVisibleOffers(emptyList())
                    if (cmd is LiveVerdictCommand.Cancel) {
                        lastPostedDedupKey?.let { OfferNotifier.cancelForKey(ctx, it) }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Parse failed", t)
            }
        }
    }

    private suspend fun processVisibleOffers(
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
                val input = OfferInput(
                    pay = offer.pay ?: 0.0,
                    stops = offer.stops ?: 1,
                    sparkMiles = offer.miles ?: 0.0,
                    sparkMinutes = offer.minutes ?: 0,
                    extraMinutes = 0,
                    orderType = offer.orderType.orEmpty(),
                    apartment = offer.rawText.contains("Apartment", ignoreCase = true),
                    roundTrip = settings.defaultRoundTrip,
                    resolvedReturnMiles = resolvedReturn?.miles,
                    resolvedReturnSource = resolvedReturn?.source ?: "default",
                )
                val offerMetrics = input.metrics(settings, calibration)
                val score = scoreOffer(input, offerMetrics, settings)
                RankedLiveOffer(offer, offerMetrics, score)
            }

        when (val cmd = engine.onVisibleOffers(ranked)) {
            is LiveVerdictCommand.Keep -> return
            is LiveVerdictCommand.Cancel -> {
                lastPostedDedupKey?.let { OfferNotifier.cancelForKey(ctx, it) }
                return
            }
            is LiveVerdictCommand.PostOrUpdate -> {
                val best = cmd.ranked.maxByOrNull { it.score.score } ?: return
                val bestKey = dedupKey(
                    best.offer.pay ?: 0.0,
                    best.offer.miles ?: 0.0,
                    best.offer.stops ?: 1,
                    best.offer.orderType,
                )

                // "Got it" on a previous verdict silences this exact offer for 5 minutes
                if (SnoozeStore(ctx).isActive(bestKey)) return

                val dao = AppDatabase.get(ctx).capturedOfferDao()

                // Bump chip: query BEFORE inserting so the current offer isn't self-matched
                val bumpChip = runCatching {
                    val history = dao.findRouteHistory(
                        miles = best.offer.miles ?: 0.0,
                        stops = best.offer.stops ?: 1,
                        orderType = best.offer.orderType.orEmpty(),
                        since = System.currentTimeMillis() - BUMP_LOOKBACK_MS,
                    )
                    BumpDetector.chip(best.offer.pay ?: 0.0, history.map { it.pay })
                }.getOrNull()

                // Capture write — engine-gated: same screen within 90 s skips re-insert
                var bestCaptureId = 0L
                if (cmd.captureThisScreen) {
                    val now = System.currentTimeMillis()
                    cmd.ranked.forEach { r ->
                        val id = runCatching {
                            dao.insert(
                                CapturedOffer(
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
                            )
                        }.getOrDefault(0L)
                        if (r === best) bestCaptureId = id
                    }
                    lastCaptureAt = SystemClock.elapsedRealtime()
                }

                OfferNotifier.post(ctx, best.offer, best.metrics, best.score, bestKey, bestCaptureId, bumpChip, settings.gasOnlyMode)
                lastPostedDedupKey = bestKey
            }
        }
    }

    private suspend fun maybeAutoFlagAcceptedFromPostAcceptScreen(
        ctx: Context,
        root: AccessibilityNodeInfo,
    ) {
        val now = SystemClock.elapsedRealtime()
        if (lastCaptureAt == 0L || now - lastCaptureAt > ACCEPT_DETECT_GATE_MS) return
        try {
            if (!looksLikePostAcceptScreen(root)) return
            val dao = AppDatabase.get(ctx).capturedOfferDao()
            val sinceMs = System.currentTimeMillis() - ACCEPT_DETECT_LOOKBACK_MS
            val updated = dao.markLatestAccepted(sinceMs)
            if (updated > 0) {
                Log.d(TAG, "auto-flagged latest capture accepted (post-accept screen)")
                lastCaptureAt = 0L
                // User has accepted — cancel the live verdict notification immediately
                val cancelCmd = engine.onUserAcceptedOrRejected()
                Log.d(TAG, "engine cancel: ${cancelCmd.reason}")
                lastPostedDedupKey?.let { OfferNotifier.cancelForKey(ctx, it) }
                lastPostedDedupKey = null

                val activeStore = ActiveTripStore.get(ctx)
                if (activeStore.state.value == null) {
                    val capture = dao.findLatestAccepted(sinceMs)
                    if (capture != null) {
                        OfferNotifier.postTripReminder(ctx, capture)
                        Log.d(TAG, "posted trip-start reminder for capture id=${capture.id}")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "post-accept detect failed (non-fatal)", t)
        }
    }

    private fun looksLikePostAcceptScreen(root: AccessibilityNodeInfo): Boolean {
        var found = false
        var sawAccept = false
        walkTextShortCircuit(root, depthLeft = 10) { text: String ->
            val lower = text.lowercase()
            if (lower.contains("accept")) { sawAccept = true; return@walkTextShortCircuit true }
            if (POST_ACCEPT_SIGNALS.any { lower.contains(it) }) { found = true; return@walkTextShortCircuit true }
            false
        }
        return found && !sawAccept
    }

    private fun walkTextShortCircuit(
        node: AccessibilityNodeInfo?,
        depthLeft: Int,
        onText: (String) -> Boolean,
    ): Boolean {
        if (node == null || depthLeft < 0) return false
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { if (onText(it)) return true }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { if (onText(it)) return true }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (walkTextShortCircuit(child, depthLeft - 1, onText)) return true
        }
        return false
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
        pkg.contains("spark", ignoreCase = true) ||
            pkg.contains("walmart", ignoreCase = true)

    private fun dedupKey(pay: Double, miles: Double, stops: Int, orderType: String?): String {
        val payCents = (pay * 100).roundToInt()
        val milesWhole = miles.roundToInt()
        val type = normalizeOrderType(orderType)
        return "$payCents|$milesWhole|$stops|$type"
    }

    private fun normalizeOrderType(orderType: String?): String {
        val t = (orderType ?: "").trim().lowercase()
        return when {
            t.contains("shopping") || t == "express" -> "shopping"
            t.contains("curbside") -> "curbside"
            t.isBlank() || t == "delivery" -> "delivery"
            else -> t
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        WatchingPip.hide(applicationContext)
    }

    companion object {
        private const val TAG = "SparkA11yService"
        // 500 ms on Pi ARM (was 350 ms) — gives the CPU more breathing room between parses
        // without meaningfully delaying offer detection on a human timescale.
        private const val DEBOUNCE_MS = 500L
        private const val ACCEPT_DETECT_GATE_MS = 5L * 60_000L
        private const val ACCEPT_DETECT_LOOKBACK_MS = 5L * 60_000L
        private const val BUMP_LOOKBACK_MS = 7L * 24 * 60 * 60_000L

        val nodeDumpArmed = AtomicBoolean(false)
        @Volatile var lastDumpFile: File? = null

        private val POST_ACCEPT_SIGNALS = listOf(
            "start trip", "pick up at", "heading to",
            "begin shopping", "begin shop", "navigate to",
        )
    }
}
