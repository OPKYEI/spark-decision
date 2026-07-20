# Spark Decision — v4.0 Implementation Spec

Repo: `github.com/OPKYEI/spark-decision`
Target module: `SparkDecisionAndroid/app/src/main/java/com/sparkdecision/app/`
Basis: analysis of 200 captured offers (`spark-captures-20260702-062740.csv`), Potsdam NY single-store rural market.

This spec is written to be handed directly to Claude Code. Work through the sections in order — Section 0 is a diagnostic that may change how Sections 2 and 3 are implemented, so do it first and report findings before writing the geocode fallback.

---

## 0. FIRST: Accessibility node tree diagnostic (do this before anything else)

**Why:** The app currently leans on OCR (`ocr/OfferOcr.kt`, `ocr/OfferTextParser.kt`) to read offer cards. OCR only sees rendered pixels, is slow, and misses fields Spark populates but visually truncates. The `AccessibilityNodeInfo` tree often contains more text than the card renders — potentially including the destination locality/area or even a full address, plus stable view IDs.

If the destination area name is available in the node tree, Sections 2 and 3 become trivial and reliable, and OCR can be demoted to a fallback.

**Task:**

Add a debug-only function to `service/SparkAccessibilityService.kt`:

```kotlin
/**
 * DEBUG ONLY. Dumps the complete accessibility node tree of the current Spark screen
 * to logcat (tag "SPARK_TREE") and to a timestamped file in the app's external files dir
 * so it can be pulled off-device without adb.
 *
 * Emits for every node: className, viewIdResourceName, text, contentDescription,
 * bounds, and depth. Do NOT filter or truncate — we are specifically hunting for
 * fields that are populated but not visually rendered.
 */
fun dumpNodeTree(root: AccessibilityNodeInfo?, label: String)
```

- Trigger it from a hidden control: long-press on the app version string in `ui/settings/SettingsScreen.kt`, which arms a "dump next offer screen" flag. The next time `onAccessibilityEvent` sees a Spark offer screen, dump once and disarm.
- Gate the whole thing behind `BuildConfig.DEBUG` or a settings toggle so it never runs in normal use.
- Add a "Share last node dump" button in Settings so the file can be exported.

**Report back:** whether the tree contains (a) destination city/town/area, (b) a full street address, (c) the tip amount separately from total pay, (d) stable `viewIdResourceName` values for pay/miles/minutes/stops. That determines whether we can drop OCR for structured fields.

---

## 1. Time model — corrected (type-aware)

**The bug being fixed:** v3 used `sparkMinutes` (straight from the offer card) as the total job time. On some batch offers this produced absurd results — a 56.7 mi / 21-stop offer showed 17 minutes → the app computed **$305/hr** and awarded it a "excellent hourly pay" bonus.

**Critical correction to my earlier draft:** an earlier v4 draft added shop time on top of the card's minutes for Shopping offers. That is WRONG and caused false rejections of 19 known-good accepts in backtest. Per the driver's direct observation of the Spark UI:

- **Shopping offers:** the card's shown minutes ALREADY includes shopping time + delivery time.
- **Curbside offers:** the card's shown minutes ALREADY includes loading time + delivery time.
- **Neither includes the return journey to the store.**

So the ONLY thing to add is the return drive. Do not add shop time. Do not add per-drop-off time on top of the card's estimate for these two types — the card already covers the work.

**Implement in `domain/OfferMetrics.kt`:**

```kotlin
/**
 * v4 time model.
 *
 * Spark's shown minutes covers the FORWARD job only:
 *   - Shopping offers:  shop time + delivery time
 *   - Curbside offers:  load time + delivery time
 * Neither includes the drive back to the store, where the driver waits for the
 * next offer. That return leg is real unpaid time and must be added.
 *
 * For UNKNOWN/other order types the card's minutes has been observed to be
 * implausible (a 56.7 mi / 21-stop offer showing 17 min). For those only, apply a
 * plausibility floor: if shown minutes is less than the bare drive time implied by
 * the forward miles, the card is not describing the job — fall back to a computed
 * estimate.
 */
```

Rules:

1. `returnMinutes = returnMiles / AVG_SPEED_MPH * 60` (see Section 2 for `returnMiles`).
2. If order type is Shopping or Curbside: `estimatedMinutes = sparkMinutes + extraMinutes + returnMinutes`.
3. Otherwise (unknown/`-` type): compute `plausibleForward = sparkMiles / AVG_SPEED_MPH * 60 + dropOffs * MIN_PER_DROPOFF`, then `estimatedMinutes = max(sparkMinutes + extraMinutes, plausibleForward) + returnMinutes`.
4. Constants at file top, tunable: `AVG_SPEED_MPH = 32.0` (rural blended), `MIN_PER_DROPOFF = 3.0`.
5. Add `estimatedMinutes: Int` as a new field on `OfferMetrics`, alongside the existing `totalMinutes` (keep the old field for display/compat).
6. All `$/hour` figures — `payPerHour`, and the new `profitPerHour` — derive from `estimatedMinutes`, never from `totalMinutes`.

Add `profitPerHour: Double = conservativeProfit / (estimatedMinutes / 60.0)` to `OfferMetrics`.

**Order type detection:** `OfferInput` currently has a `shopping: Boolean` and an `orderType: String`. Replace the boolean-only handling with an enum so Curbside is distinguishable:

```kotlin
enum class OrderType { SHOPPING, CURBSIDE, UNKNOWN }
```

Derive it from the parsed `orderType` string (case-insensitive contains "shop" → SHOPPING, contains "curbside" → CURBSIDE, else UNKNOWN). Keep the existing `shopping` boolean as a derived convenience property so call sites don't break.

---

## 2. Return distance — replace the fixed 10 miles

**Current state:** `DEFAULT_RETURN_DISTANCE_MILES = 10.0` in `OfferMetrics.kt`, applied whenever `dropOffs > 1`. It was a known-temporary placeholder. It assumes drop-offs cluster near the store, which is false in a rural market where a run can end 20+ miles out.

**Why the obvious fix is unusable:** tapping an offer to expand the full route reveals the last stop, but tapping costs seconds the driver does not have, and is impossible when several offers land simultaneously.

**The reframe:** the return leg is a property of the DESTINATION, not of the offer. Measure each destination once, cache it forever, and every future offer to that destination gets an accurate return with zero per-offer latency.

### 2a. Destination → return-distance cache (primary mechanism)

New Room entity + DAO in `data/`:

```kotlin
@Entity(tableName = "return_distances")
data class ReturnDistance(
    @PrimaryKey val areaKey: String,      // normalized: lowercase, trimmed, punctuation stripped
    val displayName: String,              // as seen on the offer card
    val returnMiles: Double,              // best current estimate
    val source: String,                   // "MEASURED" | "GEOCODED" | "MANUAL"
    val sampleCount: Int,                 // number of measured trips folded in
    val updatedAt: Long,
)
```

DAO needs: `get(areaKey)`, `upsert`, `observeAll()` (for a Settings screen listing), `delete(areaKey)`.

Resolution order when scoring an offer:
1. Look up `areaKey` in the cache → use `returnMiles` if found.
2. Else fall back to the geocoded estimate (Section 2b).
3. Else fall back to `DEFAULT_RETURN_DISTANCE_MILES` as the last resort.

Surface which source was used in the offer card UI (a small "est." vs "measured" marker), so the driver knows how much to trust the number.

### 2b. Offline geocode fallback

Bundle a small asset (`assets/area_coords.csv`) of locality → lat/long covering the store's delivery radius (St. Lawrence / Franklin county towns and hamlets — a few hundred rows at most). At runtime:

```
straightLineMiles = haversine(storeLatLong, areaLatLong)
returnMiles = straightLineMiles * RURAL_ROAD_FACTOR   // 1.3 default, tunable in Settings
```

Store lat/long is a Settings value the driver sets once (default to the Potsdam Walmart). No network calls, no latency, works offline in dead zones.

Write geocoded results into the cache with `source = "GEOCODED"` so they are visible and overrideable, and so a later measured value cleanly supersedes them.

### 2c. Auto-measure from the Trip log

The app already logs trips (`data/Trip.kt`, `TripDao.kt`) with actual vs shown miles. Extend `Trip` with a nullable `destinationAreaKey` and `measuredReturnMiles`.

When a trip completes and the driver has odometer start/end, compute the return leg as `actualMiles - sparkMiles` (the portion beyond the quoted forward route) and fold it into the cache as a running average:

```
newValue = (existing.returnMiles * existing.sampleCount + measured) / (existing.sampleCount + 1)
source = "MEASURED"
```

Guard with sanity bounds — discard any measured return below 0.5 mi or above 60 mi as a logging error, mirroring the existing `MIN_RATIO`/`MAX_RATIO` outlier handling in `CalibrationCalculator`.

### 2d. Manual override screen

A Settings sub-screen listing every cached area with its current return miles, source, and sample count, allowing manual edit and delete. This is the escape hatch when the cache learns something wrong, and it lets the driver seed known areas by hand on day one rather than waiting for trips to accumulate.

### 2e. Where the area name comes from

Depends on Section 0's findings:
- **If the node tree exposes destination locality:** read it there. Fast, exact, no OCR.
- **If not:** extend `ocr/OfferTextParser.kt` with a locality regex matched against the known-areas list (fuzzy match against `area_coords.csv` display names, since OCR will mangle some characters). Matching against a closed list is far more reliable than free-text extraction.
- **If neither works:** fall back to a one-time manual tap-and-log flow — the driver taps the offer once for a destination they have not seen before, the app records the area, and every subsequent offer to that area is instant. This preserves the "measure once, cache forever" property even with no automated extraction.

---

## 3. Scoring — profit per real hour as the master metric

**Bugs being fixed in `domain/Scoring.kt`:**

**Bug 1 — unbounded stop penalty vetoes all batches.** Current code: `score -= (dropOffs - 2)` with no cap. Backtested against a real captured offer ($79.97 / 47.9 mi / 24 stops): it scored **+8** on pay-per-mile, hourly, and profit, then took **−21** from the stop penalty for a final **−13 → REJECT**. No pay amount can survive 20+ drop-offs. This also double-counts: extra stops already cost the driver through time (lower $/hr), so a second linear penalty charges twice.

**Bug 2 — `$/mile` acts as a hard veto.** `ACCEPT` requires `ppm >= 1.0` regardless of score, so an offer with $60 profit at $0.95/mi can never be accepted. Per-mile already lives inside vehicle cost via `conservativeProfit`; using it again as a gate is double-counting.

**Bug 3 — the hourly bonus rewards fantasy numbers.** Fixed by Section 1.

**Bug 4 — `scoreSingle` and `scoreBatch` diverged.** A `pay < 8` penalty existed in one and not the other (already patched once in v3.2). Two near-identical functions will drift again. Unify them.

### Implement

Replace `scoreSingle` and `scoreBatch` with a single `scoreOffer(input, metrics)`. Keep `scoreSingle`/`scoreBatch` as thin aliases so existing call sites compile.

Master metric: `metrics.profitPerHour` — (pay − vehicle cost) ÷ estimated REAL hours including the return leg.

Thresholds, derived from the driver's own 200-offer capture set (accepted offers median $14.56 profit over ~35 min ≈ $25/hr real profit; rejected offers median $0.38 profit):

```kotlin
private const val ACCEPT_PROFIT_PER_HOUR = 18.0
private const val MAYBE_PROFIT_PER_HOUR = 12.0
private const val MIN_ABSOLUTE_PROFIT_ACCEPT = 8.0
private const val MAX_STOP_PENALTY = 3
```

All four must be user-editable in Settings — these are personal floors, not universal truths, and they will need retuning as fuel prices and the local market move.

Scoring bands:

- `profitPerHour >= 30` → +4; `>= 18` → +3; `>= 12` → +1; `< 6` → −3; else −1
- Absolute profit: `>= 20` → +2; `>= 8` → +1; `< 0` → −3
- `$/mile` becomes INFORMATIONAL, never a gate: `< 0.60` → −1 (hard on the vehicle), `>= 2.0` → +1. Remove `ppm` from all decision conditions.
- Drop-off penalty: `min(dropOffs - 2, MAX_STOP_PENALTY)` — risk only (more doors, more chances of a problem), since time cost now lives in the time model.
- Shopping → −1 (substitution/availability risk). Apartment → −1.
- Session lock: `estimatedMinutes > 90 && profitPerHour < 25` → −2.

Decision:

```
ACCEPT  if score >= 4 && profitPerHour >= ACCEPT_PROFIT_PER_HOUR && profit >= MIN_ABSOLUTE_PROFIT_ACCEPT
MAYBE   if score >= 2 || profitPerHour >= MAYBE_PROFIT_PER_HOUR
REJECT  otherwise
```

Reason strings should lead with the real numbers, e.g. `"$24/hr real profit, $31 total over ~78 min"`. On REJECT, include the nudge: decline actively rather than letting the offer time out.

---

## 4. Drop-off fatigue limit — as an explicit setting, not hidden math

The unbounded stop penalty in Bug 1 originated from a real experience: a 20-drop-off batch that was exhausting and mentally draining. That signal is legitimate — it just should not masquerade as a pay-quality judgment.

Add `maxDropOffs: Int` to `domain/Settings.kt` (default 12, `0` = no limit).

When `dropOffs > maxDropOffs`, do NOT alter the score. Instead attach a distinct high-visibility warning chip (`ui/batch/WarningChips.kt`) reading something like *"23 drop-offs — over your limit of 12"*, and have the card show the economic verdict alongside it. The driver sees "this clears your profit floor **but** exceeds your fatigue limit — your call" rather than having the app quietly bury a good offer.

---

## 5. Calibration fixes — `data/CalibrationCalculator.kt`

**Bug: censored sampling biases `extraMinutes` upward.** Each sample is clamped at ≥0 *before* averaging, so trips that ran faster than Spark's estimate are recorded as 0 instead of negative, dragging the mean up.

```kotlin
// BEFORE (bug — clamps each sample)
val minutesSamples = trips.mapNotNull { t ->
    if (t.shownMinutes <= 0) return@mapNotNull null
    (t.actualMinutes - t.shownMinutes).coerceAtLeast(0)
}

// AFTER — keep negatives, clamp the aggregate
val minutesSamples = trips.mapNotNull { t ->
    if (t.shownMinutes <= 0) return@mapNotNull null
    t.actualMinutes - t.shownMinutes
}
```

**Bug: mean is not robust.** One mis-logged trip permanently skews the multiplier. Switch both `milesMultiplier` and `extraMinutes` to the median:

```kotlin
val avgExtra = minutesSamples.sorted().let { it[it.size / 2] }.coerceAtLeast(0)
```

**Gap: the return leg is never calibrated.** `calibration.milesMultiplier` only applies on the `dropOffs <= 1` symmetric path. Once Section 2 lands, per-area measured returns supersede this entirely for multi-drop offers — make sure the fixed default is only ever reached when both the cache and the geocode fallback miss.

---

## 6. CSV export — stop poisoning the analysis dataset

`export/CsvExporter.kt` writes `pay_per_hour` computed from the card's minutes, so exported data inherits the same distortion (the 21-stop row exports as 305 $/hr). Any later analysis of the driver's own captures is corrupted.

Add columns: `estimated_minutes`, `profit_per_hour`, `return_miles`, `return_source`, `order_type`. Keep the existing columns for backward compatibility with already-exported files, but the new ones are what analysis should key on.

---

## 7. Bump / re-offer detector (new feature)

**Observed in the capture data:** Walmart re-offers unclaimed orders at progressively higher pay. Confirmed patterns from the 200-offer set:

- Same route signature (identical miles + stops + type) reappearing with climbing pay.
- One 18.4 mi / 2-stop Express run: `$18.73 → 19.54 → 21.54 → 22.54 → 23.60 → 24.41 → $38.50` over ~5 hours (+$19.77, +105%).
- A 13.2 mi run sat at $20.58, disappeared, and returned at $37.68 five hours later.
- Across all routes that climbed: average increase **~$6.31 (23%)**, max observed **$19.77**.
- Two distinct speeds: ~$1 micro-bumps within a session, and large jumps across session gaps (this is the deadline effect — the customer's delivery window closing is what forces the big raise).

**Implement:**

Add to `data/CapturedOfferDao.kt`:

```kotlin
@Query("""
    SELECT * FROM captured_offers
    WHERE miles = :miles AND stops = :stops AND orderType = :orderType
      AND capturedAt > :since
    ORDER BY capturedAt ASC
""")
suspend fun findRouteHistory(miles: Double, stops: Int, orderType: String, since: Long): List<CapturedOffer>
```

Match on rounded miles (1 decimal) to absorb OCR jitter. Look back 7 days.

Then in the live verdict path (`domain/live/LiveVerdictEngine.kt` / `RankedLiveOffer`), when an offer's route signature has prior sightings:

- If current pay is **higher** than the lowest previously seen for this signature, show a chip: *"Bumped +$X from $Y (seen N times)"*.
- If current pay is **at or near** the historical low AND the historical high for this signature was materially greater, show: *"This route has reached $Z before — likely to bump"*, i.e. a hold signal.
- If current pay is **at or above** the historical high, show: *"Highest seen for this route"* — this is the take signal.

This turns the driver's own capture history into a live negotiating position. It is the single highest-value new feature in this spec, because in a single-store market the same routes recur constantly.

Keep it purely informational — it should not modify the score. It informs a decision the driver makes.

---

## 8. Testing

`app/src/test/java/com/sparkdecision/app/domain/` currently only covers `LiveVerdictEngine`. Add:

**`OfferMetricsTest.kt`**
- Shopping offer: shown minutes are NOT inflated by shop time; only the return leg is added.
- Curbside offer: same — load time already counted, only return added.
- Unknown type with implausible minutes (56.7 mi, 21 stops, 17 min shown): the plausibility floor kicks in and `estimatedMinutes` lands in the 150–200 min range, not 17.
- Return distance resolution order: cached MEASURED wins over GEOCODED wins over the 10 mi default.
- 1-drop-off symmetric path still uses the calibration multiplier.

**`ScoringTest.kt`**
- The real 24-stop / $79.97 / 47.9 mi offer no longer scores −13. With a realistic time estimate (~178 min) it lands around $12–13/hr real profit → MAYBE, and at the observed peak bump price it should be a stronger MAYBE/ACCEPT.
- An offer at $0.95/mi with $60 profit is now ACCEPT-eligible (the ppm veto is gone).
- Stop penalty never exceeds `MAX_STOP_PENALTY`.
- `scoreSingle` and `scoreBatch` return identical results for identical input (guards against re-divergence).

**`CalibrationCalculatorTest.kt`**
- A trip that ran faster than Spark's estimate contributes a negative sample and pulls the aggregate down (regression test for the censoring bug).
- One extreme outlier does not move the median.

**Backtest harness (optional but valuable):** a JVM test that loads `spark-captures-20260702-062740.csv` from test resources and asserts the v4 verdict distribution against the driver's recorded decisions. Current v4 draft agrees with 53/60 recorded REJECTs. Use it to catch regressions when tuning thresholds.

---

## 9. Order of work

1. Section 0 (node tree diagnostic) — report findings before proceeding, they may simplify Section 2e.
2. Section 1 (type-aware time model) + Section 5 (calibration fixes) — pure domain logic, fully unit-testable.
3. Section 3 (scoring rewrite) + Section 4 (fatigue setting).
4. Section 2 (return-distance cache, geocode fallback, auto-measure, override screen) — the largest piece.
5. Section 7 (bump detector).
6. Section 6 (CSV export) and Section 8 (tests) throughout.

## 10. Guardrails

- Do not break the existing Room schema without a migration — `AppDatabase.kt` needs a version bump and migrations for the new `return_distances` table and the new `Trip` columns.
- All new thresholds and constants must be Settings-editable, not hardcoded. This driver's market (rural, single store, long routes) is unlike a metro market, and the numbers will need tuning.
- Keep every new signal informational where possible. The v3 lesson is that burying a judgment inside a score makes the app's reasoning invisible and hard to debug.
