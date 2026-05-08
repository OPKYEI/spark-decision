# Spark Decision — iOS

Native SwiftUI port of the Android app. Same scoring, same OCR-driven flow, same trip log.

## Requirements

- macOS with Xcode 15 or newer
- iOS 17 deployment target (uses SwiftData + `@Observable`)
- A real device or the iOS Simulator

## How to open this in Xcode

The repo ships as Swift source only — no `.xcodeproj`. Two paths:

### Path A — Fresh Xcode project (recommended)

1. Open Xcode → **File → New → Project → iOS → App**.
2. Product Name: `SparkDecision`. Interface: **SwiftUI**. Language: **Swift**. Storage: **SwiftData**.
3. Save anywhere — Xcode will generate `SparkDecision/SparkDecisionApp.swift`, `ContentView.swift`, `Item.swift`, etc.
4. **Delete** Xcode's auto-generated files (`SparkDecisionApp.swift`, `ContentView.swift`, `Item.swift`).
5. **Drag** every folder under `SparkDecisionIOS/SparkDecision/` (Domain, Data, OCR, Export, Features, UI, plus the two top-level `.swift` files) into the Xcode project navigator. When prompted, check "Copy items if needed" and "Create groups".
6. In the project's target settings under **Info**, add `NSPhotoLibraryUsageDescription` with a short reason like "Used to import Spark offer screenshots." (Even though `PhotosPicker` doesn't strictly need it on iOS 16+, some users still get prompted.)
7. Run on the Simulator or your device.

### Path B — XcodeGen

If you have [XcodeGen](https://github.com/yonaskolb/XcodeGen) installed:

```sh
cd SparkDecisionIOS
xcodegen generate
open SparkDecision.xcodeproj
```

`project.yml` is included.

## App structure

```
SparkDecision/
  SparkDecisionApp.swift     // @main + SwiftData modelContainer
  ContentView.swift          // TabView root
  Domain/                    // pure-Kotlin-equivalent logic in Swift
  Data/                      // SwiftData Trip, UserDefaults stores
  OCR/                       // Vision-framework OCR + regex offer parser
  Export/                    // CSV writer used by ShareLink
  Features/
    Single/   SingleOfferView
    Batch/    BatchView, BatchModel, RankedCard, ReviewCard, EditOfferSheet
    Trips/    TripsView, TripsModel, EndTripSheet
    Settings/ SettingsView
  UI/                        // theme + reusable components
```

## What this does

- Single Offer mode — same decision/score logic as Android's `scoreSingle`.
- Batch ranking with multi-screenshot import via `PhotosPicker` and Vision OCR.
- Validity gating — offers with missing pay/miles/minutes/stops show **NEEDS REVIEW**, never `ACCEPT` or `MAYBE`, and never get `#1 BEST`.
- "$/mile", "$/hour", "Profit after vehicle cost" — all dashed (`--`) when input is incomplete.
- Compact ranked cards by default; tap **Edit** for an inline corrections sheet.
- Trip log: Start Trip → Active Trip card → End Trip dialog → SwiftData store.
- Averages + CSV export via `ShareLink`.
- Settings: gas $/gal, mpg, vehicle cost $/mile, default extra shopping minutes, round-trip default. Values persist in `UserDefaults`.

## What this deliberately does NOT do

- No automation of the Spark app.
- No Spark API calls.
- No network requests at all (offline-only).
- No share-extension target (would require a separate target — not worth the complexity for v1). To OCR a screenshot, open the app and tap **Import screenshots** rather than sharing into it.
