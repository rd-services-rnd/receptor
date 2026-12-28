import Foundation

public enum TypedCommandWords {
    private static let screenWord = "screen"
    private static let typedWords: Set<String> = ["type", "pin"]
    private static let shellQuotes: Set<Character> = ["'", "\""]
    private static let backslash: Character = "\\"

    public static func couldRunTypedCommand(_ text: String) -> Bool {
        let unquoted = String(text.filter { !shellQuotes.contains($0) }).lowercased()
        let readings = [unquoted, String(unquoted.filter { $0 != backslash }), replaceBackslashEscapes(unquoted)]
        let words = Set(readings.flatMap(splitWords))
        return words.contains(screenWord) && !words.isDisjoint(with: typedWords)
    }

    private static func replaceBackslashEscapes(_ text: String) -> String {
        var out = ""
        var isEscaping = false
        for character in text {
            if isEscaping {
                out.append(" ")
                isEscaping = false
            } else if character == backslash {
                isEscaping = true
            } else {
                out.append(character)
            }
        }
        if isEscaping {
            out.append(backslash)
        }
        return out
    }

    private static func splitWords(_ text: String) -> [String] {
        text.split { !($0.isLetter || $0.isNumber) }.map(String.init)
    }
}
