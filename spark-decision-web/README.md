# Spark Decision — Web / PWA

Mobile-first React + TypeScript + Vite app. Same domain logic and decision behavior as the
Android and iOS builds. Works offline once installed to the iPhone Home Screen.

## Stack

- React 18 + TypeScript 5 + Vite 5
- `vite-plugin-pwa` (Workbox) for service worker + manifest
- `idb` for IndexedDB trip history
- `zustand` for app state
- Plain CSS (no Tailwind) — see `src/styles/globals.css`

## Layout

```
spark-decision-web/
  package.json
  index.html
  vite.config.ts
  tsconfig*.json
  tools/IconGen.java          // generates the PWA app icons (already run; PNGs in public/icons)
  public/
    manifest.json
    icons/
      icon-180.png            // apple-touch-icon (iPhone Home Screen)
      icon-192.png            // PWA manifest standard
      icon-512.png            // PWA manifest large + maskable
  src/
    main.tsx
    App.tsx
    vite-env.d.ts
    components/
      OfferCard.tsx           // ReviewCard + RankedCard
      OfferEditor.tsx
      EditOfferSheet.tsx
      MoneySplit.tsx          // AllocationBar + AllocationBlock
      WarningChips.tsx
      BottomNav.tsx
      Pill.tsx
      Field.tsx               // NumberField, TextField, Toggle, Metric
      Sheet.tsx
      AddTripSheet.tsx
      EndTripSheet.tsx
      InstallBanner.tsx
      Toast.tsx
      SettingsForm.tsx
      TripHistory.tsx
    screens/
      SingleScreen.tsx
      BatchScreen.tsx
      TripsScreen.tsx
      SettingsScreen.tsx
    lib/
      types.ts
      scoring.ts
      metrics.ts
      calibration.ts
      insights.ts
      moneySplit.ts
      format.ts
      storage.ts              // IndexedDB (trips) + localStorage (settings, active trip)
      csv.ts                  // CSV + JSON backup/restore
      store.ts                // zustand global state
    styles/
      globals.css
```

## Develop

```sh
cd spark-decision-web
npm install
npm run dev
```

Vite serves on `http://localhost:5173` by default. The PWA service worker is only registered
in production builds (Vite skips it during dev).

## Build

```sh
npm run build
npm run preview     # serves dist/ on http://localhost:4173 with --host
```

The `dist/` folder is fully static — drop it on any HTTPS host.

### Regenerate icons

PNGs are already committed under `public/icons/`. If you change the design in
`tools/IconGen.java`, run:

```sh
npm run icons
```

(requires a JDK on PATH).

## Deploy for iPhone testing

PWA service workers + IndexedDB **require HTTPS** (or `localhost`). Anything below works:

- **Vercel**: `npx vercel --prod` from the project root after `npm run build`. Set framework
  preset to "Vite". Free.
- **Netlify**: drag-drop `dist/` onto netlify.app/drop. Free.
- **GitHub Pages**: push `dist/` to a `gh-pages` branch. Free.
- **Cloudflare Pages**: Connect a Git repo, set build command `npm run build`, output `dist`.
  Free.

Once deployed, on your iPhone:

1. Open the URL in **Safari** (PWA features are flakier in Chrome on iOS).
2. Tap the **Share** button → **Add to Home Screen**.
3. The app installs as a standalone icon. Launches into the standalone shell with no Safari
   chrome and works offline.

## Data storage

- **Settings** — `localStorage` key `spark-decision/settings/v1`.
- **Active trip** — `localStorage` key `spark-decision/active-trip/v1`.
- **Trip history** — IndexedDB database `spark-decision`, store `trips`.

All of it is per-origin per-browser. There is no server, no account, no telemetry.

## Backup

Settings → **Backup JSON** exports every setting + every trip as one JSON file. **Import
backup JSON** restores from one. Restoring replaces the trip history — it does not merge.

## CSV columns

```
id, date, start_time, end_time, offer_pay, spark_miles, spark_minutes, stops, order_type,
estimated_real_miles, actual_miles, actual_minutes, gas_price_per_gallon, gas_cost,
cash_after_gas, profit_after_vehicle_cost, decision_score, worth_it, notes
```

`gas_cost`, `cash_after_gas`, and `profit_after_vehicle_cost` are recomputed at export time
from your *current* settings, so a CSV always reflects today's vehicle-cost assumption.

## What this app does NOT do

- No Spark API, no automation, no auto-accept.
- No screenshot OCR yet — Batch shows a "Screenshot OCR coming later. Enter offer fields
  manually." hint. The Android and iOS builds do OCR on-device; the browser build is manual
  entry only for v1.
- No backend, no auth, no analytics.
