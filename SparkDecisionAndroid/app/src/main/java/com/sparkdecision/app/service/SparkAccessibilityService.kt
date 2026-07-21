package com.sparkdecision.app.service

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.CapturedOffer
import com.sparkdecision.app.data.SettingsStore
import com.sparkdecision.app.domain.OfferInput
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
 *   - Uses unified [scoreOffer] (profit/hr as master metric) instead of [scoreBatch].
 *   - No longer adds extraMinutes for Shopping offers — Spark's card already includes
 *     shop+delivery time. Return leg is handled inside the metrics model.
 *   - [shopping] removed from OfferInput constructor — derived from orderType.
 *   - Node tree diagnostic: long-press version string in Settings → arms the dump flag →
 *     next offer screen writes the full tree to a file for Section 0 analysis.
 */
class SparkAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val returnResolver by lazy { com.sparkdecision.app.data.ReturnDistanceResolver(this) }
    @Volatile private var lastParseAt = 0L
    @Volatile private var lastCaptureAt = 0L

    private val recentDedup = mutableMapOf<String, Long>()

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
                // Section 0: if dump is armed, write tree and disarm.
                if (nodeDumpArmed.compareAndSet(true, false)) {
                    dumpNodeTree(root, "armed_dump")
                }

                val offers = OfferAccessibilityParser.parse(root)
                val ctx = applicationContext

                if (offers.isNotEmpty()) {
                    lastParseAt = SystemClock.elapsedRealtime()
                    val store = SettingsStore.get(ctx)
                    if (!store.current().autoCaptureEnabled) return@launch
                    val dao = AppDatabase.get(ctx).capturedOfferDao()
                    val settings = store.current()
                    offers.forEach { offer -> handleOffer(offer, settings, dao) }
                } else {
                    maybeAutoFlagAcceptedFromPostAcceptScreen(ctx, root)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Parse failed", t)
            }
        }
    }

    private suspend fun maybeAutoFlagAcceptedFromPostAcceptScreen(
        ctx: android.content.Context,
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
                val activeStore = com.sparkdecision.app.data.ActiveTripStore.get(ctx)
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

    private suspend fun handleOffer(
        offer: ParsedOffer,
        settings: com.sparkdecision.app.domain.Settings,
        dao: com.sparkdecision.app.data.CapturedOfferDao,
    ) {
        val pay = offer.pay ?: return
        val miles = offer.miles ?: return
        val minutes = offer.minutes ?: return
        val stops = offer.stops ?: 1

        if (minutes < 5 && miles >= 2.0) {
            Log.d(TAG, "skip suspicious parse: minutes=$minutes too low for miles=$miles")
            return
        }

        val key = dedupKey(pay, miles, stops, offer.orderType)
        val now = SystemClock.elapsedRealtime()
        synchronized(recentDedup) {
            val lastSeen = recentDedup[key]
            if (lastSeen != null && now - lastSeen < DEDUP_TTL_MS) {
                recentDedup[key] = now
                return
            }
            recentDedup[key] = now
            val cutoff = now - DEDUP_TTL_MS * 6
            recentDedup.entries.removeAll { it.value < cutoff }
        }

        // v4.1 Section D: resolve the return leg from the destination area when the parser
        // supplies one (null until Section-0 area extraction lands — resolver then no-ops
        // and metrics fall back to the settings default chain).
        val resolvedReturn = runCatching {
            returnResolver.resolve(offer.destinationArea, settings)
        }.getOrNull()

        val input = OfferInput(
            pay = pay,
            stops = stops,
            sparkMiles = miles,
            sparkMinutes = minutes,
            // v4: Spark's card already includes shop/load time for Shopping/Curbside.
            // The return leg is added inside metrics(). No extra minutes added here.
            extraMinutes = 0,
            orderType = offer.orderType.orEmpty(),
            apartment = offer.rawText.contains("Apartment", ignoreCase = true),
            roundTrip = settings.defaultRoundTrip,
            resolvedReturnMiles = resolvedReturn?.miles,
            resolvedReturnSource = resolvedReturn?.source ?: "default",
        )

        val calibration = if (settings.useLearnedCalibration)
            com.sparkdecision.app.data.CalibrationStore.state.value
        else com.sparkdecision.app.domain.Calibration.NONE

        val metrics = input.metrics(settings, calibration)
        val score = scoreOffer(input, metrics, settings)

        // v4.1 Section E: bump detector. Query prior sightings of this route signature
        // (7-day lookback) BEFORE inserting the current capture so it isn't self-matched.
        // Informational only — never alters the score.
        val bumpChip = runCatching {
            val history = dao.findRouteHistory(
                miles = miles,
                stops = stops,
                orderType = input.orderType,
                since = System.currentTimeMillis() - BUMP_LOOKBACK_MS,
            )
            com.sparkdecision.app.domain.BumpDetector.chip(pay, history.map { it.pay })
        }.getOrNull()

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
        val capturedId = runCatching { dao.insert(captured) }.getOrDefault(0L)
        lastCaptureAt = SystemClock.elapsedRealtime()

        OfferNotifier.post(applicationContext, offer, metrics, score, key, capturedId, bumpChip)
    }

    // ── Section 0: node tree diagnostic ──────────────────────────────────────────────────

    /**
     * Dumps the complete accessibility node tree to logcat (tag "SPARK_TREE") and to a
     * timestamped file in Downloads/SparkDecision/ so it can be pulled without ADB.
     *
     * For every node emits: depth, className, viewIdResourceName, text, contentDescription,
     * bounds. Does NOT filter — we are hunting for fields Spark populates but visually
     * truncates (e.g. destination area name, tip amount, stable view IDs).
     *
     * Triggered by Settings → long-press version string → next offer screen.
     * Gated by [nodeDumpArmed] so it fires at most once per arm.
     */
    private fun dumpNodeTree(root: AccessibilityNodeInfo?, label: String) {
        if (root == null) return
        val sb = StringBuilder()
        sb.appendLine("=== SPARK_TREE dump: $label @ ${SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())} ===")
        dumpNode(root, 0, sb)
        val output = sb.toString()

        // Logcat
        output.chunked(3000).forEach { Log.d("SPARK_TREE", it) }

        // File in app-private external files dir (no permission needed; visible via Files app).
        try {
            val dir = File(
                applicationContext.getExternalFilesDir(null), "node_dumps"
            ).apply { mkdirs() }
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
    }

    companion object {
        private const val TAG = "SparkA11yService"
        private const val DEBOUNCE_MS = 350L
        private const val DEDUP_TTL_MS = 10_000L
        private const val ACCEPT_DETECT_GATE_MS = 5L * 60_000L
        private const val ACCEPT_DETECT_LOOKBACK_MS = 5L * 60_000L
        private const val BUMP_LOOKBACK_MS = 7L * 24 * 60 * 60_000L

        /** Set true from Settings (long-press version string) to arm one node-tree dump. */
        val nodeDumpArmed = AtomicBoolean(false)

        /** Path of the most recent dump file — exposed so Settings can share it. */
        @Volatile var lastDumpFile: File? = null

        private val POST_ACCEPT_SIGNALS = listOf(
            "start trip", "pick up at", "heading to",
            "begin shopping", "begin shop", "navigate to",
        )
    }
}
