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
import kotlin.math.roundToInt

/**
 * v3.1 — minimum viable accessibility-driven offer capture, evolved from v3.0.
 *
 * Read-only: parses Spark's offer screen, scores each offer, posts a heads-up verdict
 * notification, persists the capture. **No auto-accept, no click injection, no
 * NotificationListenerService.** Those v4.x features were the suspected cause of v4.9
 * silently mass-clicking "accept" on system / ToS / permission dialogs over hours, which
 * broke the official Spark app's session state.
 *
 * Only change vs v3.0: the dedup signature now excludes minutes (the field parser drift
 * affects most) and tracks multiple recently-seen offers in a small in-memory map with a
 * 10-second TTL. v3.0's single-slot last-signature dedup with minutes in the key was the
 * source of "5 notifications for the same offer" — every re-render of the offer card with
 * slightly different minutes produced a fresh notification.
 */
class SparkAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var lastParseAt = 0L

    /** Offer signatures we've notified about recently, with their post timestamps. */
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
        // v3.4: hard package gate. The v3.0 baseline read from any non-self window, so any
        // app whose screen happened to contain "$X.XX ... X mi ... X min" text got parsed as
        // an offer (real user report: 3 phantom captures of identical $30/20mi/21min/1 stop
        // while Walmart was closed). Restrict parsing to Spark/Walmart windows only.
        if (!isSparkPackage(pkg)) return

        val root = rootInActiveWindow ?: return
        // Defence in depth: the active window's root must also be Spark. The packageName
        // on the event can lag behind the foreground window briefly during transitions.
        val rootPkg = root.packageName?.toString().orEmpty()
        if (!isSparkPackage(rootPkg)) return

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

    // v3.13: post-accept-screen auto-detection removed again. v3.12 reintroduced it with a
    // gate + try/catch but still broke verdict notifications for some users in the field.
    // Auto-detection is hard to make safe; reliable verdict firing wins. The ACCEPTED badge
    // is still set whenever the user taps the verdict notification and confirms the Start
    // Trip dialog — see TripsViewModel.startTripAndMarkAccepted (now by direct row ID).

    private suspend fun handleOffer(
        offer: ParsedOffer,
        store: SettingsStore,
        dao: com.sparkdecision.app.data.CapturedOfferDao,
    ) {
        val pay = offer.pay ?: return
        val miles = offer.miles ?: return
        val minutes = offer.minutes ?: return
        val stops = offer.stops ?: 1

        // v3.5 sanity check: minutes < 5 on a multi-mile route means the parser caught a
        // stray "1 min" / "3 min" text from somewhere on the offer card (an "expires in 1
        // min" countdown badge, "1 min walk to pickup" hint, etc.) rather than the actual
        // route time. Drop the parse — the values would produce nonsense like $695/hr.
        if (minutes < 5 && miles >= 2.0) {
            Log.d(TAG, "skip suspicious parse: minutes=$minutes too low for miles=$miles")
            return
        }

        val key = dedupKey(pay, miles, stops, offer.orderType)
        val now = SystemClock.elapsedRealtime()
        synchronized(recentDedup) {
            val lastSeen = recentDedup[key]
            if (lastSeen != null && now - lastSeen < DEDUP_TTL_MS) {
                // Same offer still visible — refresh the timestamp so suppression extends as
                // long as we keep seeing it. Without this, a 10-second TTL counted from FIRST
                // sighting silently let through a new notification every 11–22 seconds while
                // the user was staring at the offer card (real-world bug, May 2026 log).
                // Semantics: TTL means "haven't seen this offer in X seconds", not "first
                // seen X seconds ago".
                recentDedup[key] = now
                return
            }
            recentDedup[key] = now
            val cutoff = now - DEDUP_TTL_MS * 6
            recentDedup.entries.removeAll { it.value < cutoff }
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
            apartment = offer.rawText.contains("Apartment", ignoreCase = true),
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
        // v3.12: capture the insert's returned row ID so the notification tap → Start Trip
        // path can flip THIS row's accepted flag directly. The previous content-hash match
        // could miss due to value drift or multi-offer ambiguity. v3.13 keeps this; removed
        // the auto-detection that depended on lastCaptureAt.
        val capturedId = runCatching { dao.insert(captured) }.getOrDefault(0L)

        OfferNotifier.post(applicationContext, offer, metrics, score, key, capturedId)
    }

    /**
     * True when [pkg] looks like the Walmart Spark Driver app's package. Spark has shipped
     * under multiple package names historically, so we match on substrings rather than an
     * exact equality.
     */
    private fun isSparkPackage(pkg: String): Boolean =
        pkg.contains("spark", ignoreCase = true) ||
            pkg.contains("walmart", ignoreCase = true)

    /**
     * Stable dedup key: pay (cents) + miles (rounded to whole) + stops + normalized type.
     *
     * Minutes is excluded — that's the field that parser drift hits most. Miles is
     * rounded to the nearest whole mile to absorb minor route-resolution drift (4.9 vs
     * 5.1 both bucket to "5"), but kept in the key so a genuinely different offer at the
     * same pay (e.g., 4.9 mi vs 13.6 mi) gets its own notification.
     */
    private fun dedupKey(pay: Double, miles: Double, stops: Int, orderType: String?): String {
        val payCents = (pay * 100).roundToInt()
        val milesWhole = miles.roundToInt()
        // v3.5: collapse Spark's shopping variants to a single bucket. The same physical
        // offer card sometimes reads "Shopping" and sometimes "Express Shopping" across
        // re-renders (depends on which text node the parser settles on first). Including
        // those verbatim in the dedup key made one offer produce two notifications.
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

        /** Within this window, repeat sightings of the same offer signature are suppressed. */
        private const val DEDUP_TTL_MS = 10_000L
    }
}
