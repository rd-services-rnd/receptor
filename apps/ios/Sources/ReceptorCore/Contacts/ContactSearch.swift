import Foundation

public enum ContactSearch: Sendable, Equatable {
    case everyone
    case byName(String)
    case byPhone(String)
    case byEmail(String)

    private static let phoneCharacters = CharacterSet(charactersIn: "+0123456789 ()-.")
    private static let emailMarker: Character = "@"

    public static func parse(_ words: [String]) -> ContactSearch {
        let text = words.joined(separator: " ").trimmingCharacters(in: .whitespaces)
        if text.isEmpty {
            return .everyone
        }
        if text.contains(emailMarker) {
            return .byEmail(text)
        }
        let isPhone = text.unicodeScalars.allSatisfy(phoneCharacters.contains) && text.contains(where: \.isNumber)
        return isPhone ? .byPhone(text) : .byName(text)
    }
}
