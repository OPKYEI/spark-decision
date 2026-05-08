Spark Decision Android APK project (v2)

This is now a fully native Kotlin / Jetpack Compose app — no more WebView.

Three modes (bottom nav):
  1. Single   — the original single-offer decision tool.
  2. Batch    — enter or screenshot-import multiple offers, ranked best-to-worst.
  3. Trips    — Start/End an accepted trip, save it locally (Room/SQLite),
                browse history with averages, and export CSV.

Build:
  Open this folder in Android Studio (Hedgehog or newer recommended).
  Gradle sync will download Kotlin 2.0, Compose BOM, Room (KSP), and ML Kit.
  Then: Build > Build Bundle(s) / APK(s) > Build APK(s).

  The APK will appear under:
    app/build/outputs/apk/debug/app-debug.apk

Install on your Pixel:
  1. Copy app-debug.apk to your phone.
  2. Tap to install. Allow install from unknown sources when prompted.

Screenshot import:
  In the Spark app, take a screenshot of the offer screen, tap "Share",
  pick "Spark Decision". The app extracts the offer cards on-device using
  ML Kit text recognition. Correct any OCR mistakes before ranking.

Data:
  Trip logs live in a local Room/SQLite database at
  /data/data/com.sparkdecision.app/databases/spark_decision.db.
  Nothing is sent off-device.
