import Foundation

public enum JsonValueError: Error, Equatable, Sendable {
    case invalidJson
    case nonFiniteNumber
}

public enum JsonValue: Equatable, Hashable, Sendable, Codable {
    static let maxDepth = 64

    case null
    case bool(Bool)
    case int(Int64)
    case double(Double)
    case string(String)
    case array([JsonValue])
    case object([String: JsonValue])

    public var stringValue: String? {
        if case .string(let value) = self { return value }
        return nil
    }

    public var intValue: Int? {
        if case .int(let value) = self { return Int(exactly: value) }
        return nil
    }

    public var int64Value: Int64? {
        if case .int(let value) = self { return value }
        return nil
    }

    public var doubleValue: Double? {
        switch self {
        case .double(let value): value
        case .int(let value): Double(value)
        default: nil
        }
    }

    public var boolValue: Bool? {
        if case .bool(let value) = self { return value }
        return nil
    }

    public var arrayValue: [JsonValue]? {
        if case .array(let value) = self { return value }
        return nil
    }

    public var objectValue: [String: JsonValue]? {
        if case .object(let value) = self { return value }
        return nil
    }

    public subscript(key: String) -> JsonValue? {
        objectValue?[key]
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            self = .null
        } else if let value = try? container.decode(Bool.self) {
            self = .bool(value)
        } else if let value = try? container.decode(Int64.self) {
            self = .int(value)
        } else if let value = try? container.decode(Double.self) {
            self = .double(value)
        } else if let value = try? container.decode(String.self) {
            self = .string(value)
        } else if decoder.codingPath.count >= Self.maxDepth {
            throw DecodingError.dataCorruptedError(in: container, debugDescription: "JSON nested too deeply")
        } else if let value = try? container.decode([JsonValue].self) {
            self = .array(value)
        } else if let value = try? container.decode([String: JsonValue].self) {
            self = .object(value)
        } else {
            throw DecodingError.dataCorruptedError(in: container, debugDescription: "Unsupported JSON value")
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .null: try container.encodeNil()
        case .bool(let value): try container.encode(value)
        case .int(let value): try container.encode(value)
        case .double(let value): try container.encode(value)
        case .string(let value): try container.encode(value)
        case .array(let value): try container.encode(value)
        case .object(let value): try container.encode(value)
        }
    }

    public static func parseData(_ data: Data) throws -> JsonValue {
        guard let text = String(data: data, encoding: .utf8) else { throw JsonValueError.invalidJson }
        var parser = Parser(bytes: Array(text.utf8))
        let value = try parser.readValue(insideDepth: 0)
        parser.skipWhitespace()
        guard parser.at == parser.bytes.count else { throw JsonValueError.invalidJson }
        return value
    }

    public func toJsonData() throws -> Data {
        var out = ""
        try appendCompact(to: &out)
        return Data(out.utf8)
    }

    private func appendCompact(to out: inout String) throws {
        switch self {
        case .null: out.append("null")
        case .bool(let value): out.append(value ? "true" : "false")
        case .int(let value): out.append(String(value))
        case .double(let value):
            guard value.isFinite else { throw JsonValueError.nonFiniteNumber }
            out.append(String(value))
        case .string(let value): Self.appendQuoted(value, to: &out)
        case .array(let items):
            out.append("[")
            for (index, item) in items.enumerated() {
                if index > 0 { out.append(",") }
                try item.appendCompact(to: &out)
            }
            out.append("]")
        case .object(let fields):
            out.append("{")
            for (index, key) in fields.keys.sorted().enumerated() {
                if index > 0 { out.append(",") }
                Self.appendQuoted(key, to: &out)
                out.append(":")
                try fields[key]!.appendCompact(to: &out)
            }
            out.append("}")
        }
    }

    private static let hexDigits: [UInt8] = Array("0123456789abcdef".utf8)

    private static func appendQuoted(_ value: String, to out: inout String) {
        out.append("\"")
        for scalar in value.unicodeScalars {
            switch scalar.value {
            case 0x08: out.append("\\b")
            case 0x09: out.append("\\t")
            case 0x0a: out.append("\\n")
            case 0x0c: out.append("\\f")
            case 0x0d: out.append("\\r")
            case 0x22: out.append("\\\"")
            case 0x5c: out.append("\\\\")
            case 0x00...0x1f:
                out.append("\\u00")
                out.unicodeScalars.append(Unicode.Scalar(hexDigits[Int(scalar.value >> 4)]))
                out.unicodeScalars.append(Unicode.Scalar(hexDigits[Int(scalar.value & 0x0f)]))
            default:
                out.unicodeScalars.append(scalar)
            }
        }
        out.append("\"")
    }

    private struct Parser {
        let bytes: [UInt8]
        var at: Int = 0

        mutating func skipWhitespace() {
            while at < bytes.count && (bytes[at] == 0x20 || bytes[at] == 0x09 || bytes[at] == 0x0a || bytes[at] == 0x0d) {
                at += 1
            }
        }

        mutating func readValue(insideDepth outer: Int) throws -> JsonValue {
            skipWhitespace()
            guard at < bytes.count else { throw JsonValueError.invalidJson }
            switch bytes[at] {
            case 0x7b: return .object(try readObject(depth: outer + 1))
            case 0x5b: return .array(try readArray(depth: outer + 1))
            case 0x22: return .string(try readString())
            case 0x74: try expectLiteral("true"); return .bool(true)
            case 0x66: try expectLiteral("false"); return .bool(false)
            case 0x6e: try expectLiteral("null"); return .null
            case 0x2d, 0x30...0x39: return try readNumber()
            default: throw JsonValueError.invalidJson
            }
        }

        private mutating func readObject(depth: Int) throws -> [String: JsonValue] {
            guard depth <= JsonValue.maxDepth else { throw JsonValueError.invalidJson }
            try expectByte(0x7b)
            skipWhitespace()
            var object: [String: JsonValue] = [:]
            if at < bytes.count && bytes[at] == 0x7d { at += 1; return object }
            while true {
                skipWhitespace()
                let key = try readString()
                if object[key] != nil { throw JsonValueError.invalidJson }
                skipWhitespace()
                try expectByte(0x3a)
                object[key] = try readValue(insideDepth: depth)
                skipWhitespace()
                guard at < bytes.count else { throw JsonValueError.invalidJson }
                if bytes[at] == 0x7d { at += 1; return object }
                try expectByte(0x2c)
            }
        }

        private mutating func readArray(depth: Int) throws -> [JsonValue] {
            guard depth <= JsonValue.maxDepth else { throw JsonValueError.invalidJson }
            try expectByte(0x5b)
            skipWhitespace()
            var items: [JsonValue] = []
            if at < bytes.count && bytes[at] == 0x5d { at += 1; return items }
            while true {
                items.append(try readValue(insideDepth: depth))
                skipWhitespace()
                guard at < bytes.count else { throw JsonValueError.invalidJson }
                if bytes[at] == 0x5d { at += 1; return items }
                try expectByte(0x2c)
            }
        }

        private mutating func readString() throws -> String {
            try expectByte(0x22)
            var out: [UInt8] = []
            while at < bytes.count {
                let byte = bytes[at]
                if byte == 0x22 {
                    at += 1
                    guard let decoded = String(bytes: out, encoding: .utf8) else { throw JsonValueError.invalidJson }
                    return decoded
                }
                if byte < 0x20 { throw JsonValueError.invalidJson }
                if byte == 0x5c { at += 1; try readEscape(into: &out) } else { out.append(byte); at += 1 }
            }
            throw JsonValueError.invalidJson
        }

        private mutating func readEscape(into out: inout [UInt8]) throws {
            guard at < bytes.count else { throw JsonValueError.invalidJson }
            let escaped = bytes[at]
            at += 1
            switch escaped {
            case 0x22, 0x5c, 0x2f: out.append(escaped)
            case 0x62: out.append(0x08)
            case 0x66: out.append(0x0c)
            case 0x6e: out.append(0x0a)
            case 0x72: out.append(0x0d)
            case 0x74: out.append(0x09)
            case 0x75:
                let unit = try readHexCodeUnit()
                let scalar: Unicode.Scalar
                if unit >= 0xd800 && unit <= 0xdbff {
                    try expectLiteral("\\u")
                    let low = try readHexCodeUnit()
                    guard low >= 0xdc00 && low <= 0xdfff,
                          let decoded = Unicode.Scalar(0x10000 + ((UInt32(unit) - 0xd800) << 10) + (UInt32(low) - 0xdc00))
                    else { throw JsonValueError.invalidJson }
                    scalar = decoded
                } else {
                    guard let decoded = Unicode.Scalar(unit) else { throw JsonValueError.invalidJson }
                    scalar = decoded
                }
                out.append(contentsOf: scalar.utf8)
            default: throw JsonValueError.invalidJson
            }
        }

        private mutating func readHexCodeUnit() throws -> UInt16 {
            guard at + 4 <= bytes.count else { throw JsonValueError.invalidJson }
            var value: UInt16 = 0
            for index in at..<(at + 4) {
                let byte = bytes[index]
                let nibble: UInt8 = switch byte {
                case 0x30...0x39: byte - 0x30
                case 0x41...0x46: byte - 0x41 + 10
                case 0x61...0x66: byte - 0x61 + 10
                default: throw JsonValueError.invalidJson
                }
                value = (value << 4) | UInt16(nibble)
            }
            at += 4
            return value
        }

        private mutating func readNumber() throws -> JsonValue {
            let start = at
            if at < bytes.count && bytes[at] == 0x2d { at += 1 }
            guard at < bytes.count else { throw JsonValueError.invalidJson }
            if bytes[at] == 0x30 {
                at += 1
            } else if bytes[at] >= 0x31 && bytes[at] <= 0x39 {
                while at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 { at += 1 }
            } else {
                throw JsonValueError.invalidJson
            }
            var isFloating = false
            if at < bytes.count && bytes[at] == 0x2e {
                isFloating = true
                at += 1
                guard at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 else { throw JsonValueError.invalidJson }
                while at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 { at += 1 }
            }
            if at < bytes.count && (bytes[at] == 0x65 || bytes[at] == 0x45) {
                isFloating = true
                at += 1
                if at < bytes.count && (bytes[at] == 0x2b || bytes[at] == 0x2d) { at += 1 }
                guard at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 else { throw JsonValueError.invalidJson }
                while at < bytes.count && bytes[at] >= 0x30 && bytes[at] <= 0x39 { at += 1 }
            }
            guard let raw = String(bytes: bytes[start..<at], encoding: .utf8) else { throw JsonValueError.invalidJson }
            if !isFloating, let intValue = Int64(raw) { return .int(intValue) }
            guard let doubleValue = Double(raw), doubleValue.isFinite else { throw JsonValueError.invalidJson }
            return .double(doubleValue)
        }

        private mutating func expectByte(_ expected: UInt8) throws {
            guard at < bytes.count && bytes[at] == expected else { throw JsonValueError.invalidJson }
            at += 1
        }

        private mutating func expectLiteral(_ literal: String) throws {
            let expected = Array(literal.utf8)
            guard at + expected.count <= bytes.count else { throw JsonValueError.invalidJson }
            for index in 0..<expected.count where bytes[at + index] != expected[index] {
                throw JsonValueError.invalidJson
            }
            at += expected.count
        }
    }
}
