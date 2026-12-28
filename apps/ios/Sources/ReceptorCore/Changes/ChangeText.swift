import Foundation

public enum ChangeText {
    public static let none = "None"
    public static let lineLimit = 500
    public static let notesLimit = 5000
    private static let joiners: Set<Unicode.Scalar> = ["\u{200C}", "\u{200D}"]
    private static let variationSelectors: ClosedRange<Unicode.Scalar> = "\u{FE00}"..."\u{FE0F}"
    private static let noteBreaks: Set<Unicode.Scalar> = ["\n", "\t"]
    private static let webSchemes: Set<String> = ["http", "https"]

    static func parseLine(_ text: String, option: String) throws -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.unicodeScalars.contains(where: { isHidden($0) || noteBreaks.contains($0) }) else {
            throw UsageError("--\(option) has a line break or a hidden character")
        }
        return try requireLength(trimmed, option: option, limit: lineLimit)
    }

    static func parseRequiredLine(_ text: String, option: String) throws -> String {
        let line = try parseLine(text, option: option)
        guard !line.isEmpty else {
            throw UsageError("--\(option) can't be empty")
        }
        return line
    }

    static func parseNotes(_ text: String, option: String) throws -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.unicodeScalars.contains(where: isHidden) else {
            throw UsageError("--\(option) has a hidden character")
        }
        return try requireLength(trimmed, option: option, limit: notesLimit)
    }

    static func parseWebAddress(_ text: String, option: String) throws -> String {
        let line = try parseLine(text, option: option)
        guard !line.isEmpty else {
            return line
        }
        guard let parts = URLComponents(string: line), let scheme = parts.scheme?.lowercased(),
              webSchemes.contains(scheme), parts.host?.isEmpty == false else {
            throw UsageError("--\(option) needs a web address that starts with https://")
        }
        return line
    }

    static func toShown(_ text: String) -> String {
        shorten(text, toVisible: RequestText.toVisible)
    }

    static func toShownLine(_ text: String) -> String {
        shorten(text, toVisible: RequestText.toVisibleLine)
    }

    private static func shorten(_ text: String, toVisible: (String) -> String) -> String {
        guard text.count > notesLimit else {
            return toVisible(text)
        }
        return "\(toVisible(String(text.prefix(notesLimit))))… and \(text.count - notesLimit) more characters"
    }

    private static func requireLength(_ text: String, option: String, limit: Int) throws -> String {
        guard text.unicodeScalars.count <= limit else {
            throw UsageError("--\(option) can hold at most \(limit) characters")
        }
        return text
    }

    private static func isHidden(_ scalar: Unicode.Scalar) -> Bool {
        if noteBreaks.contains(scalar) || joiners.contains(scalar) || variationSelectors.contains(scalar) {
            return false
        }
        switch scalar.properties.generalCategory {
        case .control, .lineSeparator, .paragraphSeparator: return true
        default: return scalar.properties.isDefaultIgnorableCodePoint
        }
    }
}
