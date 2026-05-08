import Foundation

enum CSVExporter {

    private static let headers = [
        "id", "date", "start_time", "end_time", "offer_pay",
        "spark_miles", "spark_minutes", "stops", "order_type",
        "estimated_real_miles", "actual_miles", "actual_minutes",
        "gas_price_per_gallon", "gas_cost", "cash_after_gas",
        "profit_after_vehicle_cost", "decision_score", "worth_it", "notes"
    ]

    /// Build a temp-file CSV URL. Gas / cash / profit columns are computed at export time using
    /// the user's *current* settings — the export always reflects today's assumptions.
    static func writeCSV(
        trips: [Trip],
        gasPricePerGallon: Double,
        mpg: Double,
        vehicleCostPerMile: Double
    ) throws -> URL {
        let dateFmt = DateFormatter()
        dateFmt.dateFormat = "yyyy-MM-dd"
        let timeFmt = DateFormatter()
        timeFmt.dateFormat = "HH:mm:ss"

        var lines: [String] = []
        lines.append(headers.joined(separator: ","))

        for t in trips {
            // Round-trip default for estimated real miles since that's how the app ranks.
            let realMiles = t.shownMiles * 2.0
            let actualMiles = t.actualMiles
            let milesForCost = actualMiles ?? realMiles
            let gasCost = milesForCost * (gasPricePerGallon / mpg)
            let cashAfterGas = t.pay - gasCost
            let profit = actualMiles.map { t.pay - $0 * vehicleCostPerMile }

            let row: [String] = [
                t.id.uuidString,
                dateFmt.string(from: t.startTimestamp),
                timeFmt.string(from: t.startTimestamp),
                timeFmt.string(from: t.endTimestamp),
                String(format: "%.2f", t.pay),
                String(format: "%.2f", t.shownMiles),
                String(t.shownMinutes),
                String(t.stops),
                t.orderType,
                String(format: "%.2f", realMiles),
                actualMiles.map { String(format: "%.2f", $0) } ?? "",
                String(t.actualMinutes),
                String(format: "%.2f", t.gasPricePerGallon),
                String(format: "%.2f", gasCost),
                String(format: "%.2f", cashAfterGas),
                profit.map { String(format: "%.2f", $0) } ?? "",
                String(t.decisionScore),
                t.worthIt ? "yes" : "no",
                t.notes,
            ].map(escape)
            lines.append(row.joined(separator: ","))
        }

        let csv = lines.joined(separator: "\n") + "\n"
        let stampFmt = DateFormatter()
        stampFmt.dateFormat = "yyyyMMdd_HHmmss"
        let stamp = stampFmt.string(from: Date())
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("spark_trips_\(stamp).csv")
        try csv.data(using: .utf8)?.write(to: url, options: .atomic)
        return url
    }

    private static func escape(_ s: String) -> String {
        let needsQuoting = s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")
        guard needsQuoting else { return s }
        return "\"" + s.replacingOccurrences(of: "\"", with: "\"\"") + "\""
    }
}
