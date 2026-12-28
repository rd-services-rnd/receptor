import Foundation

public struct RequestWords: Codable, Sendable, Equatable {
    public static let maxCharacters = 120
    public static let emptyMessage = "Say what you need, for example \"this year's invoices\"."
    public static let tooLongMessage = "Keep it to \(maxCharacters) characters."
    private static let quoteMarks: Set<Character> = ["\"", "\u{201C}", "\u{201D}", "\u{201E}", "\u{201F}", "\u{00AB}", "\u{00BB}", "\u{FF02}"]

    public let text: String

    private init(text: String) {
        self.text = text
    }

    public static func parse(_ raw: String) throws -> RequestWords {
        let text = String(ShownText.clean(raw).map { quoteMarks.contains($0) ? "'" : $0 })
        guard text.contains(where: { $0.isLetter || $0.isNumber }) else {
            throw UsageError(emptyMessage)
        }
        guard text.count <= maxCharacters, text.unicodeScalars.count <= maxCharacters * 2 else {
            throw UsageError(tooLongMessage)
        }
        return RequestWords(text: text)
    }

    public var quoted: String {
        "“\(RequestText.toVisibleLine(text))”"
    }

    public func isSame(as other: RequestWords) -> Bool {
        text.lowercased() == other.text.lowercased()
    }
}

public enum FileRequestAnswer: Codable, Sendable, Equatable {
    case shared(itemId: String)
    case declined
}

public struct FileRequest: Codable, Sendable, Equatable, Identifiable {
    public static let openMs: Int64 = 24 * 3_600_000
    public static let quietAfterDeclineMs: Int64 = 3_600_000

    public let id: String
    public let connectionId: String
    public let words: RequestWords
    public let expiresAtMs: Int64
    public let answer: FileRequestAnswer?
    public let answeredAtMs: Int64?

    public init(id: String, connectionId: String, words: RequestWords, askedAtMs: Int64) {
        self.init(
            id: id,
            connectionId: connectionId,
            words: words,
            expiresAtMs: askedAtMs + Self.openMs,
            answer: nil,
            answeredAtMs: nil
        )
    }

    private init(
        id: String,
        connectionId: String,
        words: RequestWords,
        expiresAtMs: Int64,
        answer: FileRequestAnswer?,
        answeredAtMs: Int64?
    ) {
        self.id = id
        self.connectionId = connectionId
        self.words = words
        self.expiresAtMs = expiresAtMs
        self.answer = answer
        self.answeredAtMs = answeredAtMs
    }

    public func isOpen(nowMs: Int64) -> Bool {
        answer == nil && nowMs < expiresAtMs
    }

    public func isQuieting(nowMs: Int64) -> Bool {
        guard answer == .declined, let answeredAtMs else {
            return false
        }
        return nowMs < answeredAtMs + Self.quietAfterDeclineMs
    }

    func answering(_ answer: FileRequestAnswer, atMs: Int64) -> FileRequest {
        FileRequest(id: id, connectionId: connectionId, words: words, expiresAtMs: expiresAtMs, answer: answer, answeredAtMs: atMs)
    }
}
