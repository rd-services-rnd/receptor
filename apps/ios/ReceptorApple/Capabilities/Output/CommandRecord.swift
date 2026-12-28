import Foundation
import ReceptorCore

struct CommandField: Sendable, Equatable {
    let key: String
    let value: JsonValue
}

struct CommandRecord: Sendable, Equatable {
    let fields: [CommandField]

    init(fields: [CommandField]) {
        self.fields = fields
    }

    init(_ pairs: KeyValuePairs<String, JsonValue?>) {
        fields = pairs.compactMap { key, value in
            value.map { CommandField(key: key, value: $0) }
        }
    }

    var keys: [String] {
        fields.map(\.key)
    }

    func find(_ key: String) -> JsonValue? {
        fields.first { $0.key == key }?.value
    }

    func select(_ keys: [String]) -> CommandRecord {
        CommandRecord(fields: keys.map { CommandField(key: $0, value: find($0) ?? .null) })
    }

    func toJsonLine() -> String {
        let body = fields.map { Self.encode(.string($0.key)) + ":" + Self.encode($0.value) }
        return "{" + body.joined(separator: ",") + "}"
    }

    func toPlainLines() -> String {
        fields.map { "\($0.key): \(Self.toPlain($0.value))" }.joined(separator: "\n")
    }

    static func toPlain(_ value: JsonValue) -> String {
        switch value {
        case .null: ""
        case .bool(let flag): flag ? "true" : "false"
        case .int(let number): String(number)
        case .double(let number): String(number)
        case .string(let text): text
        case .array(let items): items.map(toPlain).joined(separator: ",")
        case .object: encode(value)
        }
    }

    static func encode(_ value: JsonValue) -> String {
        do {
            return String(decoding: try value.toJsonData(), as: UTF8.self)
        } catch {
            AppLog.record(.commandValueUnencodable)
            return "null"
        }
    }
}

extension JsonValue {
    static func text(_ value: String?) -> JsonValue? {
        guard let value, !value.isEmpty else {
            return nil
        }
        return .string(value)
    }

    static func number(_ value: Double?) -> JsonValue? {
        guard let value, value.isFinite else {
            return nil
        }
        return .double(value)
    }

    static func rounded(_ value: Double?, places: Int) -> JsonValue? {
        guard let value, value.isFinite else {
            return nil
        }
        let scale = pow(10.0, Double(places))
        return .double((value * scale).rounded() / scale)
    }

    static func count(_ value: Int) -> JsonValue {
        .int(Int64(value))
    }

    static func texts(_ values: [String]) -> JsonValue? {
        values.isEmpty ? nil : .array(values.map(JsonValue.string))
    }
}
