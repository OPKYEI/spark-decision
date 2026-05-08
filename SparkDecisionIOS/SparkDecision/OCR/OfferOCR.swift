import Foundation
import UIKit
import Vision

enum OCRError: Error, LocalizedError {
    case noCGImage
    case visionFailed(Error)

    var errorDescription: String? {
        switch self {
        case .noCGImage: return "Couldn't read the image."
        case .visionFailed(let e): return "OCR failed: \(e.localizedDescription)"
        }
    }
}

/// Wraps Vision text recognition. Returns the raw observations so the parser can do its own
/// vertical clustering — Vision doesn't group lines into "blocks" the way ML Kit does.
enum OfferOCR {

    struct Line {
        let text: String
        /// Top-down Y coordinate in normalized image space (0 at top, 1 at bottom).
        /// Vision delivers boxes with origin at bottom-left, so we flip during conversion.
        let topY: Double
        let bottomY: Double
        let height: Double
    }

    static func extract(from image: UIImage) async throws -> [ParsedOffer] {
        let lines = try await recognize(image)
        return OfferTextParser.parseCards(lines: lines)
    }

    private static func recognize(_ image: UIImage) async throws -> [Line] {
        guard let cgImage = image.cgImage else { throw OCRError.noCGImage }
        return try await withCheckedThrowingContinuation { (cont: CheckedContinuation<[Line], Error>) in
            let request = VNRecognizeTextRequest { request, error in
                if let error = error { cont.resume(throwing: OCRError.visionFailed(error)); return }
                let observations = (request.results as? [VNRecognizedTextObservation]) ?? []
                let lines: [Line] = observations.compactMap { obs in
                    guard let candidate = obs.topCandidates(1).first else { return nil }
                    let box = obs.boundingBox // normalized, origin bottom-left
                    let topY = 1.0 - Double(box.maxY)
                    let bottomY = 1.0 - Double(box.minY)
                    return Line(
                        text: candidate.string,
                        topY: topY,
                        bottomY: bottomY,
                        height: Double(box.height)
                    )
                }
                cont.resume(returning: lines)
            }
            request.recognitionLevel = .accurate
            request.usesLanguageCorrection = false
            // Spark numbers and labels are short — disable language model so "$31.66" doesn't
            // get auto-corrected to a word.

            let handler = VNImageRequestHandler(cgImage: cgImage, options: [:])
            DispatchQueue.global(qos: .userInitiated).async {
                do {
                    try handler.perform([request])
                } catch {
                    cont.resume(throwing: OCRError.visionFailed(error))
                }
            }
        }
    }
}
