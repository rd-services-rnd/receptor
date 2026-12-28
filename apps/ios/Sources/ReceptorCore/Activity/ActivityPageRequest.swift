import Foundation

public enum ActivityCursor: Sendable, Equatable, Hashable {
    case newest
    case before(seq: Int64)
}

public enum ActivityPageRequestError: Error, Sendable, Equatable {
    case unreadableCursor
    case unreadableLimit
}

public struct ActivityPageRequest: Sendable, Equatable, Hashable {
    public static let beforeKey = "before"
    public static let limitKey = "limit"
    public static let defaultLimit = 50
    public static let maxLimit = 200
    private static let maxDigits = 18

    public let cursor: ActivityCursor
    public let limit: Int

    public init(cursor: ActivityCursor, limit: Int) {
        self.cursor = cursor
        self.limit = limit
    }

    public static func parse(query: [String: String]) throws -> ActivityPageRequest {
        try parse(before: query[beforeKey], limit: query[limitKey])
    }

    public static func parse(before: String?, limit: String?) throws -> ActivityPageRequest {
        ActivityPageRequest(cursor: try parseCursor(before), limit: try parseLimit(limit))
    }

    private static func parseCursor(_ before: String?) throws -> ActivityCursor {
        guard let before else {
            return .newest
        }
        guard let seq = findDigits(before), seq > 0 else {
            throw ActivityPageRequestError.unreadableCursor
        }
        return .before(seq: seq)
    }

    private static func parseLimit(_ limit: String?) throws -> Int {
        guard let limit else {
            return defaultLimit
        }
        guard let count = findDigits(limit), count >= 1, count <= Int64(maxLimit) else {
            throw ActivityPageRequestError.unreadableLimit
        }
        return Int(count)
    }

    private static func findDigits(_ text: String) -> Int64? {
        let bytes = Array(text.utf8)
        guard !bytes.isEmpty, bytes.count <= maxDigits, bytes.allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }) else {
            return nil
        }
        return Int64(text)
    }
}
