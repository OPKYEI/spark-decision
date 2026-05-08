import Foundation
import SwiftData

@Model
final class Trip {
    @Attribute(.unique) var id: UUID = UUID()

    // What Spark showed at offer time
    var pay: Double = 0
    var shownMiles: Double = 0
    var shownMinutes: Int = 0
    var stops: Int = 1
    var orderType: String = ""

    // Trip lifecycle
    var startTimestamp: Date = Date()
    var endTimestamp: Date = Date()
    var odometerStart: Double?
    var odometerEnd: Double?

    // Captured at trip end
    var gasPricePerGallon: Double = 4.75
    var decisionScore: Int = 0
    var worthIt: Bool = false
    var notes: String = ""

    init(
        pay: Double,
        shownMiles: Double,
        shownMinutes: Int,
        stops: Int,
        orderType: String,
        startTimestamp: Date,
        endTimestamp: Date,
        odometerStart: Double?,
        odometerEnd: Double?,
        gasPricePerGallon: Double,
        decisionScore: Int,
        worthIt: Bool,
        notes: String
    ) {
        self.pay = pay
        self.shownMiles = shownMiles
        self.shownMinutes = shownMinutes
        self.stops = stops
        self.orderType = orderType
        self.startTimestamp = startTimestamp
        self.endTimestamp = endTimestamp
        self.odometerStart = odometerStart
        self.odometerEnd = odometerEnd
        self.gasPricePerGallon = gasPricePerGallon
        self.decisionScore = decisionScore
        self.worthIt = worthIt
        self.notes = notes
    }

    var actualMinutes: Int {
        max(Int(endTimestamp.timeIntervalSince(startTimestamp) / 60), 0)
    }

    var actualMiles: Double? {
        guard let s = odometerStart, let e = odometerEnd, e >= s else { return nil }
        return e - s
    }

    var payPerHour: Double {
        let m = actualMinutes
        return m > 0 ? pay / (Double(m) / 60.0) : 0
    }

    var payPerActualMile: Double? {
        guard let m = actualMiles, m > 0 else { return nil }
        return pay / m
    }
}
