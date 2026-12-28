import Foundation

public enum SyncedEntry: Sendable, Equatable {
    case actionAndTime(seq: Int64, ts: Int64, action: String)
    case withConnection(seq: Int64, ts: Int64, action: String, connection: String)
    case withDetail(seq: Int64, ts: Int64, action: String, connection: String, detail: String, outcome: String)

    public enum Field: String, CaseIterable, Sendable {
        case type
        case seq
        case ts
        case action
        case connection
        case detail
        case outcome
    }

    public enum Shape: String, CaseIterable, Sendable {
        case time
        case connection
        case detail
    }

    public static func build(_ entry: AuditEntry) -> SyncedEntry {
        switch SyncShare.find(action: entry.action) {
        case .actionAndTime:
            return .actionAndTime(seq: entry.seq, ts: entry.ts, action: entry.action)
        case .detail:
            return buildWithDetail(entry, detail: entry.detail)
        case .command:
            guard !TypedCommandWords.couldRunTypedCommand(entry.detail) else {
                return .withConnection(seq: entry.seq, ts: entry.ts, action: entry.action, connection: entry.actor)
            }
            return buildWithDetail(entry, detail: Redact.hideCodes(entry.detail))
        }
    }

    public var seq: Int64 {
        switch self {
        case .actionAndTime(let seq, _, _), .withConnection(let seq, _, _, _), .withDetail(let seq, _, _, _, _, _):
            seq
        }
    }

    public var shape: Shape {
        switch self {
        case .actionAndTime:
            .time
        case .withConnection:
            .connection
        case .withDetail:
            .detail
        }
    }

    public func toJson() -> [String: JsonValue] {
        switch self {
        case .actionAndTime(let seq, let ts, let action):
            return buildFields(seq: seq, ts: ts, action: action, [:])
        case .withConnection(let seq, let ts, let action, let connection):
            return buildFields(seq: seq, ts: ts, action: action, [.connection: connection])
        case .withDetail(let seq, let ts, let action, let connection, let detail, let outcome):
            return buildFields(
                seq: seq,
                ts: ts,
                action: action,
                [.connection: connection, .detail: detail, .outcome: outcome]
            )
        }
    }

    private func buildFields(seq: Int64, ts: Int64, action: String, _ texts: [Field: String]) -> [String: JsonValue] {
        var fields: [String: JsonValue] = [
            Field.type.rawValue: .string(shape.rawValue),
            Field.seq.rawValue: .int(seq),
            Field.ts.rawValue: .int(ts),
            Field.action.rawValue: .string(action),
        ]
        for (field, text) in texts {
            fields[field.rawValue] = .string(text)
        }
        return fields
    }

    private static func buildWithDetail(_ entry: AuditEntry, detail: String) -> SyncedEntry {
        .withDetail(
            seq: entry.seq,
            ts: entry.ts,
            action: entry.action,
            connection: entry.actor,
            detail: detail,
            outcome: entry.outcome
        )
    }
}
