import Foundation

public struct UploadName: Sendable, Equatable {
    static let maxLength = 120
    static let maxBytes = 200
    private static let punctuation = Set("._- ()".unicodeScalars)
    private static let replacement: Unicode.Scalar = "_"
    private static let fallbackPrefix = "upload-"

    public let value: String

    public static func parse(_ raw: String?, nowMs: Int64) -> UploadName {
        let last = (raw ?? "").split(omittingEmptySubsequences: false) { $0 == "/" || $0 == "\\" }.last ?? ""
        let trimmed = last.trimmingCharacters(in: .whitespacesAndNewlines).precomposedStringWithCanonicalMapping
        let allowed = trimmed.unicodeScalars.map { isAllowed($0) ? $0 : replacement }.drop { $0 == "." }
        let name = takeWithinLimits(allowed)
        return UploadName(value: name.isEmpty ? fallbackPrefix + String(nowMs) : name)
    }

    public func buildCandidate(attempt: Int) -> String {
        guard attempt > 0 else {
            return value
        }
        guard let dot = value.lastIndex(of: "."), dot > value.startIndex else {
            return "\(value)-\(attempt)"
        }
        return "\(value[..<dot])-\(attempt)\(value[dot...])"
    }

    private static func isAllowed(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter, .decimalNumber: true
        default: punctuation.contains(scalar)
        }
    }

    private static func takeWithinLimits(_ scalars: ArraySlice<Unicode.Scalar>) -> String {
        var name = String.UnicodeScalarView()
        var bytes = 0
        for scalar in scalars.prefix(maxLength) {
            bytes += UTF8.width(scalar)
            guard bytes <= maxBytes else {
                break
            }
            name.append(scalar)
        }
        return String(name)
    }
}
