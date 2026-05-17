# Spark Decision

An Android helper app for Walmart Spark Drivers. Reads each offer card as it appears, scores the math (pay, miles, time, vehicle cost), and posts a heads-up notification with a verdict — ACCEPT / MAYBE / REJECT — so you can decide before the offer expires.

## Recommended build

**v3.14 (`android-v3.14-restore-auto-detect`) is the current latest build.**

Everything in v3.9 plus:
- **Accepted-offer tracking** — captures get a green `ACCEPTED` badge once you confirm the Start Trip dialog (direct row-ID lookup, no fuzzy matching). Plus a gated, isolated auto-detector that watches for Spark's post-accept screen text and flags the matching capture when you accept in Spark without tapping our notification.
- **"Accepted" filter** in the redesigned Captures-tab filter dropdowns.
- **Cleaner filter UI** — single row of compact dropdown chips (`When · Today ▾` / `Verdict · All ▾`) instead of the v3.9 double row of FilterChips.

**Fall-back stable**: `android-v3.9-quality-of-life` — proven on multiple shifts, no accepted-tracking, simpler.

Latest APK: <https://github.com/OPKYEI/spark-decision/releases/tag/android-v3.14-restore-auto-detect>

## What's also in v3.14

- Single-offer manual calculator with **screenshot import** (OCRs a Spark offer screenshot and pre-fills the form).
- Batch ranking screen for comparing multiple offers.
- Trip logging with start/end odometer, captured pay, miles, and minutes.
- Money allocation: gas reserve / car reserve / safe-to-spend / optional tax reserve.
- Learned calibration (after 10+ logged trips, the app adjusts the miles multiplier from your actual driving).
- In-app **Diagnostics card** (Settings → Diagnostics) — one-tap log capture + share via Phone Link / email / any messaging app. No ADB required.

## Version history

| Tag | Status | Notes |
|---|---|---|
| `android-v3.14-restore-auto-detect` | Current latest | v3.12 functionality with the version bumped to clear the v3.13 confusion. Adds accepted-offer tracking (badge + filter + dialog-confirm + auto-detection) on top of v3.9. |
| `android-v3.13-drop-auto-detect-keep-id-mark` | Withdrawn | Removed auto-detection in error. The "v3.12 doesn't fire" report it was responding to turned out to be a notification permission off on the device, not a v3.12 bug. v3.14 reverts it. |
| `android-v3.12-capture-id-and-safer-auto-detect` | Functional | Same code as v3.14 (which is preferred since version number is monotonic). |
| `android-v3.11-fix-v3.10-migration` | Functional | Fixed v3.10's silent migration crash, dropped auto-detection. |
| `android-v3.10-auto-detect-accepted` | Withdrawn | Migration bug killed verdict notifications. Fixed in v3.11. |
| `android-v3.9-quality-of-life` | **Stable fall-back** | Trip flow + dashboard + tap-to-expand + filters + permissions watchdog + onboarding + phase-time editing + share summary. Field-confirmed May 13. No accepted-tracking. Fall back to this if anything in v3.10+ breaks. |
| `android-v3.8-capture-reason` | Stable predecessor | Empty defaults on Single/Batch + reason text on expanded captures. |
| `android-v3.7-trip-flow` | Stable predecessor | First version of trip flow with notification-tap → Start Trip dialog + persistent banner + sub-phase buttons. |
| `android-v3.6-compact-cards` | Stable predecessor | Compact two-line capture cards + alternating tones + visible verdict stripe + About card. |
| `android-v3.5-capture-clarity` | Stable predecessor | First version of card-clarity pass — verdict stripe wasn't visible (fixed in 3.6). CSV file share, orderType normalization, minutes sanity check. |
| `android-v3.4-spark-package-gate` | Stable predecessor | Hard Spark-only parsing gate + parser hardening. |
| `android-v3.3-dedup-ttl-refresh` | Stable predecessor | TTL refresh-on-sighting fix + Captures Share button. |
| `android-v3.2-math-recalibration` | Stable predecessor | $/mile thresholds and stops/long-trip penalties recalibrated; dead `heavy`/`badWeather` inputs dropped. |
| `android-v3.1-dedup-fix` | Stable predecessor | First build that delivered one notification per offer reliably. |
| `android-v3.0-autocapture-initial` | Stable predecessor | Worked reliably but produced duplicate notifications on parser drift. |
| `android-v4.0` through `v4.9` | **Deprecated** | Cascading regressions. v4.5–v4.7 silenced the verdict entirely; v4.9 silently injected clicks into Spark's UI over hours and broke the official Spark app's session state. Tags retained for git archaeology only — do not install. |

## Architecture

```
Spark Driver offer card
        │
        ▼
AccessibilityService (read-only)
        │  parse pay/miles/minutes/stops/orderType
        ▼
Scoring + Allocation (pure functions)
        │
        ▼
Heads-up notification (NotificationCompat)
```

No NotificationListenerService. No auto-accept. No click injection. The accessibility service reads the tree; nothing in this app writes back to Spark.

## Building

```
.\scripts\build-android.ps1 -Version vX.Y-label
```

Requires JDK 17 (`C:\Program Files\Eclipse Adoptium\jdk-17.0.19.10-hotspot`) and Android SDK (`C:\AndroidSdk`). The script archives the APK to `releases/`, refreshes `SparkDecision.apk` at the repo root, creates a git tag, and uploads the APK as a GitHub Release asset.

Working tree must be clean before tagging — the script refuses to tag dirty trees.
