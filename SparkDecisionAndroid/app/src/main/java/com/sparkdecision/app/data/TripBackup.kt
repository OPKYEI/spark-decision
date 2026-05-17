package com.sparkdecision.app.data

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v3.16: write a CSV of every completed trip into the user's Downloads folder on every
 * trip-save, so trip data survives uninstall. Android's auto-backup runs only when the
 * device is idle + charging + on WiFi with a 24-hour minimum interval — so uninstalls
 * sooner than that lose the data. Downloads files are user-visible (survives uninstall,
 * survives factory reset to a degree, syncable to Google Drive separately) and require no
 * permission on Android 10+ via MediaStore.
 *
 * One file per calendar day, overwritten in-place as the day's trips accumulate. Keeps a
 * rolling history without filling the device with hundreds of timestamped files.
 *
 * On reinstall, the user can [importFromUri] a previously-exported CSV to repopulate the
 * trips table.
 */
object TripBackup {

    private const val TAG = "TripBackup"
    private const val BACKUP_BASENAME = "spark-decision-trips"

    /**
     * Write the full trips list to Downloads/spark-decision-trips-YYYY-MM-DD.csv. Same-day
     * calls overwrite the existing file (we always re-write the entire trip log, not just
     * the new row, so the latest CSV is a complete snapshot).
     */
    fun autoBackup(
        context: Context,
        trips: List<Trip>,
        gasPricePerGallon: Double,
        mpg: Double,
        vehicleCostPerMile: Double,
    ) {
        if (trips.isEmpty()) return
        val csv = buildCsv(trips, gasPricePerGallon, mpg, vehicleCostPerMile)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val name = "$BACKUP_BASENAME-$today.csv"
        try {
            writeToDownloads(context, name, csv)
            Log.d(TAG, "auto-backup wrote ${trips.size} trips to Downloads/$name")
        } catch (t: Throwable) {
            Log.w(TAG, "auto-backup failed (non-fatal)", t)
        }
    }

    /**
     * Parse a previously-exported CSV and insert rows into the trips table. Idempotent —
     * existing rows with the same (startTimestamp, pay) tuple are skipped, so repeated
     * imports don't duplicate. Returns the number of NEW trips actually inserted.
     */
    suspend fun importFromUri(context: Context, uri: android.net.Uri): Int {
        val csv = context.contentResolver.openInputStream(uri)?.use {
            it.bufferedReader().readText()
        } ?: return 0

        val dao = AppDatabase.get(context).tripDao()
        var inserted = 0
        for (row in parseTripCsv(csv)) {
            val existing = dao.findByStartAndPay(row.startTimestamp, row.pay)
            if (existing == null) {
                dao.insert(row)
                inserted++
            }
        }
        return inserted
    }

    private fun writeToDownloads(context: Context, displayName: String, contents: String) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

        // Find any existing same-name row so same-day re-writes overwrite instead of stacking.
        val existing = resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(displayName, "${Environment.DIRECTORY_DOWNLOADS}/"),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }

        val targetUri = if (existing != null) {
            android.content.ContentUris.withAppendedId(collection, existing)
        } else {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/")
            }
            resolver.insert(collection, values) ?: return
        }

        resolver.openOutputStream(targetUri, "wt")?.use { out ->
            out.write(contents.toByteArray(Charsets.UTF_8))
        }
    }

    /** Build the same CSV format as [CsvExporter] so files round-trip cleanly. */
    private fun buildCsv(
        trips: List<Trip>,
        gasPricePerGallon: Double,
        mpg: Double,
        vehicleCostPerMile: Double,
    ): String {
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val header = listOf(
            "id", "pay", "shownMiles", "shownMinutes", "stops", "orderType",
            "startTimestamp", "startTimestampReadable", "endTimestamp", "endTimestampReadable",
            "odometerStart", "odometerEnd", "actualMiles", "actualMinutes",
            "gasPricePerGallon", "mpgAtCapture", "vehicleCostPerMileAtCapture",
            "decisionScore", "worthIt", "notes",
        ).joinToString(",")
        return buildString {
            append(header).append('\n')
            for (t in trips) {
                append(t.id).append(',')
                append("%.2f".format(t.pay)).append(',')
                append("%.2f".format(t.shownMiles)).append(',')
                append(t.shownMinutes).append(',')
                append(t.stops).append(',')
                append(csvEscape(t.orderType)).append(',')
                append(t.startTimestamp).append(',')
                append(df.format(Date(t.startTimestamp))).append(',')
                append(t.endTimestamp).append(',')
                append(df.format(Date(t.endTimestamp))).append(',')
                append(t.odometerStart?.toString().orEmpty()).append(',')
                append(t.odometerEnd?.toString().orEmpty()).append(',')
                append(t.actualMiles?.let { "%.2f".format(it) }.orEmpty()).append(',')
                append(t.actualMinutes).append(',')
                append("%.2f".format(t.gasPricePerGallon)).append(',')
                append("%.2f".format(mpg)).append(',')
                append("%.3f".format(vehicleCostPerMile)).append(',')
                append(t.decisionScore).append(',')
                append(if (t.worthIt) "yes" else "no").append(',')
                append(csvEscape(t.notes)).append('\n')
            }
        }
    }

    private fun parseTripCsv(csv: String): List<Trip> {
        val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 2) return emptyList()
        // First line is the header — we look up column indices by name so re-orderings
        // between export versions don't break import.
        val header = parseRow(lines[0])
        fun col(name: String) = header.indexOf(name)
        val iPay = col("pay")
        val iShownMiles = col("shownMiles")
        val iShownMinutes = col("shownMinutes")
        val iStops = col("stops")
        val iOrderType = col("orderType")
        val iStart = col("startTimestamp")
        val iEnd = col("endTimestamp")
        val iOdoStart = col("odometerStart")
        val iOdoEnd = col("odometerEnd")
        val iGas = col("gasPricePerGallon")
        val iScore = col("decisionScore")
        val iWorth = col("worthIt")
        val iNotes = col("notes")
        if (iPay < 0 || iStart < 0 || iEnd < 0) return emptyList()

        val out = mutableListOf<Trip>()
        for (i in 1 until lines.size) {
            val cells = parseRow(lines[i])
            fun str(idx: Int) = if (idx >= 0 && idx < cells.size) cells[idx] else ""
            fun dbl(idx: Int) = str(idx).toDoubleOrNull()
            fun lng(idx: Int) = str(idx).toLongOrNull()
            val pay = dbl(iPay) ?: continue
            val start = lng(iStart) ?: continue
            val end = lng(iEnd) ?: continue
            out += Trip(
                pay = pay,
                shownMiles = dbl(iShownMiles) ?: 0.0,
                shownMinutes = str(iShownMinutes).toIntOrNull() ?: 0,
                stops = str(iStops).toIntOrNull() ?: 1,
                orderType = str(iOrderType),
                startTimestamp = start,
                endTimestamp = end,
                odometerStart = dbl(iOdoStart),
                odometerEnd = dbl(iOdoEnd),
                gasPricePerGallon = dbl(iGas) ?: 4.75,
                decisionScore = str(iScore).toIntOrNull() ?: 0,
                worthIt = str(iWorth).equals("yes", ignoreCase = true) || str(iWorth) == "true",
                notes = str(iNotes),
            )
        }
        return out
    }

    /** Minimal CSV row parser — handles quoted fields and embedded commas. */
    private fun parseRow(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        var inQuotes = false
        while (i < line.length) {
            val c = line[i]
            when {
                inQuotes && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    sb.append('"'); i += 2; continue
                }
                c == '"' -> { inQuotes = !inQuotes }
                c == ',' && !inQuotes -> { out += sb.toString(); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString()
        return out
    }

    private fun csvEscape(s: String): String =
        if (s.contains(',') || s.contains('"') || s.contains('\n')) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else s
}
