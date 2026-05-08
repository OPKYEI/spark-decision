package com.sparkdecision.app.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.sparkdecision.app.data.Trip
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CsvExporter {

    private val HEADERS = listOf(
        "id",
        "date",
        "start_time",
        "end_time",
        "offer_pay",
        "spark_miles",
        "spark_minutes",
        "stops",
        "order_type",
        "estimated_real_miles",
        "actual_miles",
        "actual_minutes",
        "gas_price_per_gallon",
        "gas_cost",
        "cash_after_gas",
        "profit_after_vehicle_cost",
        "decision_score",
        "worth_it",
        "notes",
    )

    /**
     * Build and share a CSV. Gas cost / cash-after-gas / profit-after-vehicle-cost are computed
     * at export time using the user's *current* settings, since we don't snapshot those values
     * per trip — that way the export always reflects today's assumptions.
     */
    fun writeAndShare(
        context: Context,
        trips: List<Trip>,
        gasPricePerGallon: Double,
        mpg: Double,
        vehicleCostPerMile: Double,
    ): Intent {
        val csv = buildCsv(trips, gasPricePerGallon, mpg, vehicleCostPerMile)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "spark_trips_$stamp.csv").apply { writeText(csv) }

        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Spark trip log")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun buildCsv(
        trips: List<Trip>,
        gasPricePerGallon: Double,
        mpg: Double,
        vehicleCostPerMile: Double,
    ): String {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val time = SimpleDateFormat("HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.append(HEADERS.joinToString(",")).append('\n')
        for (t in trips) {
            val realMiles = t.shownMiles * 2.0  // round-trip default; matches default UI mode
            val actualMiles = t.actualMiles
            // Use actual miles if logged, otherwise estimated real miles, for cost calculations.
            val milesForCost = actualMiles ?: realMiles
            val gasCost = milesForCost * (gasPricePerGallon / mpg)
            val cashAfterGas = t.pay - gasCost
            val profit = actualMiles?.let { t.pay - it * vehicleCostPerMile }

            sb.append(
                listOf(
                    t.id.toString(),
                    date.format(Date(t.startTimestamp)),
                    time.format(Date(t.startTimestamp)),
                    time.format(Date(t.endTimestamp)),
                    "%.2f".format(t.pay),
                    "%.2f".format(t.shownMiles),
                    t.shownMinutes.toString(),
                    t.stops.toString(),
                    t.orderType,
                    "%.2f".format(realMiles),
                    actualMiles?.let { "%.2f".format(it) }.orEmpty(),
                    t.actualMinutes.toString(),
                    "%.2f".format(t.gasPricePerGallon),
                    "%.2f".format(gasCost),
                    "%.2f".format(cashAfterGas),
                    profit?.let { "%.2f".format(it) }.orEmpty(),
                    t.decisionScore.toString(),
                    if (t.worthIt) "yes" else "no",
                    t.notes,
                ).joinToString(",") { escape(it) }
            ).append('\n')
        }
        return sb.toString()
    }

    private fun escape(s: String): String {
        val needsQuoting = s.contains(',') || s.contains('"') || s.contains('\n') || s.contains('\r')
        return if (needsQuoting) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }
}
