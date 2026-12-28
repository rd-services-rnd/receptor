import Foundation

public struct ParsedRequest: Sendable, Equatable {
    public let id: JsonValue?
    public let method: String
    public let operation: RequestOperation
    public let version: String
    public let isModern: Bool

    public var isNotification: Bool {
        id == nil
    }

    public init(
        id: JsonValue?,
        method: String,
        operation: RequestOperation,
        version: String,
        isModern: Bool
    ) {
        self.id = id
        self.method = method
        self.operation = operation
        self.version = version
        self.isModern = isModern
    }
}

public struct McpReply: Sendable, Equatable {
    public let status: Int
    public let body: [String: JsonValue]?

    public init(status: Int, body: [String: JsonValue]?) {
        self.status = status
        self.body = body
    }
}

public enum Parsed: Sendable, Equatable {
    case ok(ParsedRequest)
    case fail(McpReply)
}
