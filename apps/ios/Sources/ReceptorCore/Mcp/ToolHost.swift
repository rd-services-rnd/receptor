import Foundation

public struct ToolInputError: Error, Sendable, Equatable {
    public let message: String

    public init(_ message: String) {
        self.message = message
    }
}

public struct ToolDef: Sendable, Equatable {
    public let name: String
    public let title: String
    public let description: String
    public let inputSchema: [String: JsonValue]
    public let annotations: [String: JsonValue]?

    public init(
        name: String,
        title: String,
        description: String,
        inputSchema: [String: JsonValue],
        annotations: [String: JsonValue]? = nil
    ) {
        self.name = name
        self.title = title
        self.description = description
        self.inputSchema = inputSchema
        self.annotations = annotations
    }

    public func toJson() -> [String: JsonValue] {
        var result: [String: JsonValue] = [
            "name": .string(name),
            "title": .string(title),
            "description": .string(description),
            "inputSchema": .object(inputSchema),
        ]
        if let annotations {
            result["annotations"] = .object(annotations)
        }
        return result
    }
}

public struct ToolResult: Sendable, Equatable {
    public let content: [[String: JsonValue]]
    public let structured: JsonValue?
    public let isError: Bool

    public init(
        content: [[String: JsonValue]],
        structured: JsonValue? = nil,
        isError: Bool = false
    ) {
        self.content = content
        self.structured = structured
        self.isError = isError
    }

    public func toJson() -> [String: JsonValue] {
        var result: [String: JsonValue] = [
            "content": .array(content.map { .object($0) }),
            "isError": .bool(isError),
        ]
        if let structured {
            result["structuredContent"] = structured
        }
        return result
    }

    public static func text(
        _ text: String,
        structured: JsonValue? = nil,
        isError: Bool = false
    ) -> ToolResult {
        ToolResult(content: [textContent(text)], structured: structured, isError: isError)
    }

    public static func textContent(_ text: String) -> [String: JsonValue] {
        [
            "type": .string("text"),
            "text": .string(text),
        ]
    }

    public static func imageContent(base64: String, mimeType: String) -> [String: JsonValue] {
        [
            "type": .string("image"),
            "data": .string(base64),
            "mimeType": .string(mimeType),
        ]
    }
}

public struct ToolContext: Sendable {
    public let principal: Principal
    public let clientName: String?
    public let progress: @Sendable (String) async -> Void

    public init(
        principal: Principal,
        clientName: String?,
        progress: @escaping @Sendable (String) async -> Void
    ) {
        self.principal = principal
        self.clientName = clientName
        self.progress = progress
    }
}

public protocol ToolHost: Sendable {
    func tools(principal: Principal) -> [ToolDef]
    func call(name: String, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult
}

extension JsonValue {
    var primitiveContent: String? {
        switch self {
        case .string(let value): value
        case .int(let value): String(value)
        case .double(let value): String(value)
        case .bool(let value): value ? "true" : "false"
        case .null, .array, .object: nil
        }
    }

    func toIntLossy() -> Int? {
        switch self {
        case .int(let value):
            Int(clamping: value)
        case .double(let value):
            Self.doubleToIntSaturating(value)
        case .string(let value):
            Double(value).flatMap(Self.doubleToIntSaturating)
        case .bool, .null, .array, .object:
            nil
        }
    }

    private static func doubleToIntSaturating(_ value: Double) -> Int? {
        guard value.isFinite else { return nil }
        if value >= Double(Int.max) { return Int.max }
        if value <= Double(Int.min) { return Int.min }
        return Int(value)
    }

    func toBoolStrict() -> Bool? {
        switch self {
        case .bool(let value):
            value
        case .string(let value):
            switch value {
            case "true": true
            case "false": false
            default: nil
            }
        case .int, .double, .null, .array, .object:
            nil
        }
    }
}

extension Dictionary where Key == String, Value == JsonValue {
    func findText(_ key: String) -> String? {
        self[key]?.stringValue
    }

    func findNonBlankText(_ key: String) -> String? {
        guard let value = findText(key), !value.isBlank else {
            return nil
        }
        return value
    }
}

extension String {
    var isBlank: Bool {
        unicodeScalars.allSatisfy { scalar in
            scalar.properties.isWhitespace || (scalar.value >= 0x1c && scalar.value <= 0x1f)
        }
    }
}
