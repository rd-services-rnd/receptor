import Foundation
import ReceptorProtocol

public enum ReceptorCommandLine: Sendable, Equatable {
    case accepted(argv: [String], stdin: String?)
    case refused(what: String)

    private static let program = "receptor"
    private static let tabStrippingHeredoc = "<<-"
    private static let plainPunctuation: Set<Unicode.Scalar> = Set("-_./:=@,+%~".unicodeScalars)
    private static let doubleQuoteEscapable: Set<Unicode.Scalar> = Set("\"\\".unicodeScalars)
    private static let doubleQuoteExpanding: Set<Unicode.Scalar> = Set("$`".unicodeScalars)
    private static let empty = "an empty command"
    private static let otherProgram = "a program other than receptor"
    private static let assignment = "`VAR=`"
    private static let job = "`receptor job`"
    private static let lineBreak = "a line break"
    private static let unclosedQuote = "an unclosed quote"
    private static let otherHeredoc = "a heredoc other than <<'EOF'"
    private static let secondHeredoc = "a second heredoc"
    private static let unfinishedHeredoc = "an unfinished heredoc"
    private static let afterHeredoc = "text after the heredoc"

    public static func parse(_ line: String) -> ReceptorCommandLine {
        let trimmed = trimWhitespace(line)
        var scanner = Scanner(scalars: Array(trimmed))
        do {
            return try scanner.readCommand()
        } catch let refusal as Refusal {
            return .refused(what: refusal.what)
        } catch {
            return .refused(what: empty)
        }
    }

    public static func isOneReceptorCommand(_ line: String) -> Bool {
        if case .accepted = parse(line) {
            return true
        }
        return false
    }

    private static func trimWhitespace(_ line: String) -> ArraySlice<Unicode.Scalar> {
        let all = Array(line.unicodeScalars)
        var start = 0
        while start < all.count && isWhitespace(all[start]) {
            start += 1
        }
        var end = all.count
        while end > start && isWhitespace(all[end - 1]) {
            end -= 1
        }
        return all[start..<end]
    }

    private static func isWhitespace(_ scalar: Unicode.Scalar) -> Bool {
        scalar.properties.isWhitespace || (scalar.value >= 0x1c && scalar.value <= 0x1f)
    }

    private static func nameScalar(_ scalar: Unicode.Scalar) -> String {
        scalar == "`" ? "`` ` ``" : "`\(scalar)`"
    }

    private final class Refusal: Error {
        let what: String

        init(_ what: String) {
            self.what = what
        }
    }

    private struct Scanner {
        let scalars: [Unicode.Scalar]
        var at: Int = 0

        mutating func readCommand() throws -> ReceptorCommandLine {
            var words: [String] = []
            var delimiter: String?
            while true {
                skipBlanks()
                if at >= scalars.count {
                    if delimiter != nil {
                        throw Refusal(unfinishedHeredoc)
                    }
                    return .accepted(argv: try requireReceptorArguments(words), stdin: nil)
                }
                if scalars[at] == "\n" {
                    guard let tag = delimiter else {
                        throw Refusal(lineBreak)
                    }
                    at += 1
                    return .accepted(argv: try requireReceptorArguments(words), stdin: try readBody(tag))
                }
                if startsWithHeredoc() {
                    if startsWithTabStrippingHeredoc() {
                        throw Refusal("`\(tabStrippingHeredoc)`")
                    }
                    if delimiter != nil {
                        throw Refusal(secondHeredoc)
                    }
                    at += 2
                    skipBlanks()
                    delimiter = try readDelimiter()
                    continue
                }
                words.append(try readWord())
            }
        }

        private func requireReceptorArguments(_ words: [String]) throws -> [String] {
            guard let first = words.first else {
                throw Refusal(empty)
            }
            if first != program {
                throw Refusal(first.contains("=") ? assignment : otherProgram)
            }
            if words.count > 1 && words[1] == CommandConstants.jobGroup {
                throw Refusal(job)
            }
            return Array(words.dropFirst())
        }

        private func readBody(_ delimiter: String) throws -> String {
            let lines = scalars[at...].split(separator: "\n", omittingEmptySubsequences: false).map {
                String(String.UnicodeScalarView($0))
            }
            guard let end = lines.firstIndex(of: delimiter) else {
                throw Refusal(unfinishedHeredoc)
            }
            if lines.dropFirst(end + 1).contains(where: { line in
                line.unicodeScalars.contains { !ReceptorCommandLine.isWhitespace($0) }
            }) {
                throw Refusal(afterHeredoc)
            }
            return lines.prefix(end).map { "\($0)\n" }.joined()
        }

        private mutating func readDelimiter() throws -> String {
            guard at < scalars.count, scalars[at] == "'" || scalars[at] == "\"" else {
                throw Refusal(otherHeredoc)
            }
            let quote = scalars[at]
            guard let close = scalars[(at + 1)...].firstIndex(of: quote) else {
                throw Refusal(unclosedQuote)
            }
            let tagScalars = scalars[(at + 1)..<close]
            at = close + 1
            if tagScalars.isEmpty || !tagScalars.allSatisfy(Self.isPlain) {
                throw Refusal(otherHeredoc)
            }
            if at < scalars.count && !Self.isBlank(scalars[at]) && scalars[at] != "\n" {
                throw Refusal(otherHeredoc)
            }
            return String(String.UnicodeScalarView(tagScalars))
        }

        private mutating func readWord() throws -> String {
            var word: [Unicode.Scalar] = []
            while at < scalars.count && !Self.isBlank(scalars[at]) && scalars[at] != "\n" {
                let scalar = scalars[at]
                switch scalar {
                case "'":
                    word.append(contentsOf: try readSingleQuoted())
                case "\"":
                    word.append(contentsOf: try readDoubleQuoted())
                default:
                    if Self.isPlain(scalar) {
                        word.append(scalar)
                        at += 1
                    } else {
                        throw Refusal(ReceptorCommandLine.nameScalar(scalar))
                    }
                }
            }
            return String(String.UnicodeScalarView(word))
        }

        private mutating func readSingleQuoted() throws -> ArraySlice<Unicode.Scalar> {
            guard let close = scalars[(at + 1)...].firstIndex(of: "'") else {
                throw Refusal(unclosedQuote)
            }
            let slice = scalars[(at + 1)..<close]
            at = close + 1
            return slice
        }

        private mutating func readDoubleQuoted() throws -> [Unicode.Scalar] {
            var word: [Unicode.Scalar] = []
            at += 1
            while at < scalars.count {
                let scalar = scalars[at]
                if scalar == "\"" {
                    at += 1
                    return word
                }
                if doubleQuoteExpanding.contains(scalar) {
                    throw Refusal(ReceptorCommandLine.nameScalar(scalar))
                }
                if scalar == "\\" {
                    guard at + 1 < scalars.count, doubleQuoteEscapable.contains(scalars[at + 1]) else {
                        throw Refusal(ReceptorCommandLine.nameScalar(scalar))
                    }
                    word.append(scalars[at + 1])
                    at += 2
                    continue
                }
                word.append(scalar)
                at += 1
            }
            throw Refusal(unclosedQuote)
        }

        private func startsWithHeredoc() -> Bool {
            at + 1 < scalars.count && scalars[at] == "<" && scalars[at + 1] == "<"
        }

        private func startsWithTabStrippingHeredoc() -> Bool {
            at + 2 < scalars.count && scalars[at] == "<" && scalars[at + 1] == "<" && scalars[at + 2] == "-"
        }

        private mutating func skipBlanks() {
            while at < scalars.count && Self.isBlank(scalars[at]) {
                at += 1
            }
        }

        private static func isBlank(_ scalar: Unicode.Scalar) -> Bool {
            scalar == " " || scalar == "\t"
        }

        private static func isPlain(_ scalar: Unicode.Scalar) -> Bool {
            switch scalar.properties.generalCategory {
            case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter, .decimalNumber:
                return true
            default:
                return plainPunctuation.contains(scalar)
            }
        }
    }
}
