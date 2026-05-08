import Foundation

/// One offer card pulled out of OCR text. Any field can be nil if OCR couldn't find it,
/// which is why the user gets to correct each value before ranking.
struct ParsedOffer: Equatable {
    var pay: Double?
    var stops: Int?
    var miles: Double?
    var minutes: Int?
    var orderType: String?
    var rawText: String
}
