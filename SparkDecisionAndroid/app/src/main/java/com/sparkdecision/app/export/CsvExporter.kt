package com.sparkdecision.app.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.sparkdecision.app.data.Trip
import com.sparkdecision.app.domain.OfferInput
import com.sparkdecision.app.domain.Settings
import com.sparkdecision.app.domain.metrics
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
        // v4: realistic estimated minutes including return leg; replaces the distorted
        // spark_minutes-based pay_per_hour that was poisoning analysis of batch routes.
        "estimated_minutes",
        "return_miles",
        "return_source",
        "gas_price_per_gallon",
        "gas_cost",
        "cash_after_gas",
        "profit_after_vehicle_cost",
        // v4: the real master metric — profit after vehicle cost divided by estimated real hours.
        "profit_per_hour",
        "decision_score",
        "worth_it",
        "notes",
    )

    fun writeAndShare(
        context: Context,
        trips: List<Trip>,
        gasPricePerGallon: Double,
        mpg: Double,
        vehicleCostPerMile: Double,
    ): Intent {
        val settings = Settings.DEFAULT.copy(
            gasPricePerGallon = gasPricePerGallon,
            mpg = mpg,
            vehicleCostPerMile = vehicleCostPerMile,
        )
        val csv = buildCsv(trips, settings)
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

    private fun buildCsv(trips: List<Trip>, settings: Settings): String {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val time = SimpleDateFormat("HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.append(HEADERS.joinToString(",")).append('\n')
        for (t in trips) {
            // Reconstruct OfferInput from trip data so we can compute v4 metrics at export time.
            val input = OfferInput(
                pay = t.pay,
                stops = t.stops,
                sparkMiles = t.shownMiles,
                sparkMinutes = t.shownMinutes,
                extraMinutes = 0,
                orderType = t.orderType,
                apartment = false,
                roundTrip = true,
            )
            val m = input.metrics(settings)

            val actualMiles = t.actualMiles
            val milesForCost = actualMiles ?: m.realMiles
            val gasCost = milesForCost * (settings.gasPricePerGallon / settings.mpg)
            val cashAfterGas = t.pay - gasCost
            val profit = actualMiles?.let { t.pay - it * settings.vehicleCostPerMile }
            val profitPerHour = if (t.actualMinutes > 0 && profit != null)
                profit / (t.actualMinutes / 60.0) else m.profitPerHour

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
                    "%.2f".format(m.realMiles),
                    actualMiles?.let { "%.2f".format(it) }.orEmpty(),
                    t.actualMinutes.toString(),
                    m.estimatedMinutes.toString(),
                    // v4.1: trips that recorded a measured return leg export the real value,
                    // not the reconstructed default estimate.
                    "%.1f".format(t.measuredReturnMiles ?: m.returnMiles),
                    if (t.measuredReturnMiles != null) "measured" else m.returnSource,
                    "%.2f".format(t.gasPricePerGallon),
                    "%.2f".format(gasCost),
                    "%.2f".format(cashAfterGas),
                    profit?.let { "%.2f".format(it) }.orEmpty(),
                    "%.2f".format(profitPerHour),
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
