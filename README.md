# Spark Decision

An Android helper app for Walmart Spark Drivers. Reads each offer card as it appears, scores the math (pay, miles, time, vehicle cost), and posts a heads-up notification with a verdict — ACCEPT / MAYBE / REJECT — so you can decide before the offer expires.

## Recommended build

**v3.9 (`android-v3.9-quality-of-life`) is the current stable, recommended build — *crème de la crème*.**

Everything in v3.6 plus:
- Trip flow: notification tap → Start Trip dialog → persistent banner with sub-phase buttons (At store / Left store / Drop-offs / End trip).
- Daily/weekly/monthly budget dashboard on the Trips tab.
- Tap-to-expand capture cards showing the verdict reasoning.
- Captures filter chips (decision + date) and a CSV file share that includes only the filtered subset.
- Permissions watchdog banner that warns when accessibility/notifications are off.
- First-launch onboarding dialog.
- Active-trip phase-time editing (tap any phase row to adjust the timestamp).
- Sharable text summary of the current period's earnings.

Latest APK: <https://github.com/OPKYEI/spark-decision/releases/tag/android-v3.9-quality-of-life>

## What's also in v3.9

- Single-offer manual calculator with **screenshot import** (OCRs a Spark offer screenshot and pre-fills the form).
- Batch ranking screen for comparing multiple offers.
- Trip logging with start/end odometer, captured pay, miles, and minutes.
- Money allocation: gas reserve / car reserve / safe-to-spend / optional tax reserve.
- Learned calibration (after 10+ logged trips, the app adjusts the miles multiplier from your actual driving).
- In-app **Diagnostics card** (Settings → Diagnostics) — one-tap log capture + share via Phone Link / email / any messaging app. No ADB required.

## Version history

| Tag | Status | Notes |
|---|---|---|
| `android-v3.9-quality-of-life` | **Stable, recommended (crème de la crème)** | Trip flow + dashboard + tap-to-expand + filters + permissions watchdog + onboarding + phase-time editing + share summary. Field-confirmed May 13. Fall back to this when anything new breaks. |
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
