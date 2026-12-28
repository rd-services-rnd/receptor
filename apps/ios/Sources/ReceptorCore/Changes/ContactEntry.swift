import Foundation

public enum ContactLabel: String, Sendable, Equatable, CaseIterable {
    case mobile = "mobile"
    case home = "home"
    case work = "work"
    case main = "main"
    case school = "school"
    case other = "other"
}

public struct ContactEntry: Sendable, Equatable {
    public static let phoneMaxChars = 64
    public static let emailMaxChars = 254
    public static let maxEntries = 20
    private static let phoneCharacters = CharacterSet(charactersIn: "+0123456789 ()-.*#,;")
    private static let phoneMinDigits = 3
    private static let phoneLabels: [ContactLabel] = [.mobile, .home, .work, .main, .school, .other]
    private static let emailLabels: [ContactLabel] = [.home, .work, .school, .other]

    public let label: ContactLabel?
    public let value: String

    static func parsePhone(_ text: String, option: String) throws -> ContactEntry {
        let entry = try parse(text, option: option, labels: phoneLabels)
        guard entry.value.count <= phoneMaxChars,
              entry.value.unicodeScalars.allSatisfy(phoneCharacters.contains),
              entry.value.filter(\.isNumber).count >= phoneMinDigits else {
            throw UsageError("--\(option) needs a phone number, got '\(entry.value)'")
        }
        return entry
    }

    static func parseEmail(_ text: String, option: String) throws -> ContactEntry {
        let entry = try parse(text, option: option, labels: emailLabels)
        let parts = entry.value.split(separator: "@", omittingEmptySubsequences: false)
        guard entry.value.count <= emailMaxChars, parts.count == 2, parts.allSatisfy({ !$0.isEmpty }),
              !entry.value.contains(where: \.isWhitespace) else {
            throw UsageError("--\(option) needs an email address, got '\(entry.value)'")
        }
        return entry
    }

    private static func parse(_ text: String, option: String, labels: [ContactLabel]) throws -> ContactEntry {
        let line = try ChangeText.parseRequiredLine(text, option: option)
        guard let colon = line.firstIndex(of: ":") else {
            return ContactEntry(label: nil, value: line)
        }
        let word = line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
        guard let label = ContactLabel(rawValue: word), labels.contains(label) else {
            throw UsageError("--\(option) takes a label from \(labels.map(\.rawValue).joined(separator: ", ")), got '\(word)'")
        }
        return ContactEntry(label: label, value: line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces))
    }
}
