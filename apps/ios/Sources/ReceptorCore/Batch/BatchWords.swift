import Foundation

public enum BatchWords {
    private static let shellOnly: Set<Unicode.Scalar> = Set("`;|&<>".unicodeScalars)
    private static let plainPunctuation: Set<Unicode.Scalar> = Set("-_./:=@,+%".unicodeScalars)

    public static func parse(_ line: String) throws(UsageError) -> [String] {
        let scalars = Array(line.unicodeScalars)
        var words: [String] = []
        var word: String.UnicodeScalarView?
        var at = 0
        while at < scalars.count {
            let scalar = scalars[at]
            if scalar == "'" {
                guard let end = scalars[(at + 1)...].firstIndex(of: "'") else {
                    throw UsageError("a ' quote isn't closed")
                }
                word = (word ?? .init()) + scalars[(at + 1)..<end]
                at = end
            } else if scalar == "\"" {
                let quoted = try readDoubleQuoted(scalars, from: at + 1)
                word = (word ?? .init()) + quoted.text
                at = quoted.end
            } else if scalar == "\\", at + 1 < scalars.count {
                at += 1
                word = (word ?? .init()) + [scalars[at]]
            } else if scalar.properties.isWhitespace {
                words += [word].compactMap { $0 }.map(String.init)
                word = nil
            } else if word == nil, shellOnly.contains(scalar) {
                throw UsageError("'\(scalar)' isn't allowed: steps are receptor arguments, not shell")
            } else {
                word = (word ?? .init()) + [scalar]
            }
            at += 1
        }
        return words + [word].compactMap { $0 }.map(String.init)
    }

    public static func quote(_ word: String) -> String {
        if !word.isEmpty, word.unicodeScalars.allSatisfy(isPlain) {
            return word
        }
        return "'" + word.replacingOccurrences(of: "'", with: "'\\''") + "'"
    }

    private static func readDoubleQuoted(
        _ scalars: [Unicode.Scalar],
        from start: Int
    ) throws(UsageError) -> (text: [Unicode.Scalar], end: Int) {
        var text: [Unicode.Scalar] = []
        var at = start
        while at < scalars.count, scalars[at] != "\"" {
            if scalars[at] == "\\", at + 1 < scalars.count {
                at += 1
            }
            text.append(scalars[at])
            at += 1
        }
        guard at < scalars.count else {
            throw UsageError("a \" quote isn't closed")
        }
        return (text, at)
    }

    private static func isPlain(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter, .decimalNumber: true
        default: plainPunctuation.contains(scalar)
        }
    }
}
