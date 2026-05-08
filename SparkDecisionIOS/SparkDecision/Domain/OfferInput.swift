import Foundation

/// Raw fields the user (or OCR) provides about a Spark offer.
struct OfferInput: Equatable {
    var pay: Double = 0
    var stops: Int = 1
    var sparkMiles: Double = 0
    var sparkMinutes: Int = 0
    var extraMinutes: Int = 0
    var orderType: String = ""
    var shopping: Bool = false
    var heavy: Bool = false
    var apartment: Bool = false
    var badWeather: Bool = false
    var roundTrip: Bool = true
}
