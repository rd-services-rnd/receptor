import Foundation

public enum ChangeKind: Sendable, Equatable, CaseIterable {
    case add
    case edit
    case delete
}

public enum ChangeRow: Sendable, Equatable {
    case fact(label: String, value: String)
    case change(label: String, before: String, after: String)

    var label: String {
        switch self {
        case .fact(let label, _), .change(let label, _, _): label
        }
    }

    static func listEdit(name: [ChangeRow], changes: [ChangeRow], details: [ChangeRow]) -> [ChangeRow] {
        let changed = Set(changes.map(\.label))
        let isUnchanged = { (row: ChangeRow) in !changed.contains(row.label) }
        return name.filter(isUnchanged) + changes + details.filter(isUnchanged)
    }

    static func listFacts(
        _ facts: KeyValuePairs<String, String?>,
        toShown: (String) -> String = ChangeText.toShownLine
    ) -> [ChangeRow] {
        facts.compactMap { label, value in
            guard let value, !value.isEmpty else {
                return nil
            }
            return .fact(label: label, value: toShown(value))
        }
    }

    static func find(
        _ label: String,
        before: String?,
        after: String?,
        toShown: (String) -> String = ChangeText.toShownLine
    ) -> ChangeRow? {
        let (before, after) = (before ?? "", after ?? "")
        guard before != after else {
            return nil
        }
        return .change(
            label: label,
            before: before.isEmpty ? ChangeText.none : toShown(before),
            after: after.isEmpty ? ChangeText.none : toShown(after)
        )
    }
}

public struct ChangePreview: Sendable, Equatable {
    public static let undoneBand = "Can’t be undone"

    public let kind: ChangeKind
    public let item: String
    public let rows: [ChangeRow]
    public let warning: String?
    public let count: Int

    public init(kind: ChangeKind, item: String, rows: [ChangeRow], warning: String? = nil, count: Int = 1) {
        self.kind = kind
        self.item = item
        self.rows = rows
        self.warning = warning
        self.count = count
    }

    public var band: String? {
        kind == .delete ? Self.undoneBand : nil
    }
}

public enum ChangeResult<Item: Sendable & Equatable>: Sendable, Equatable {
    case saved(Item)
    case deleted(id: String)
}

public struct PreparedChange<Outcome: Sendable>: Sendable {
    public let preview: ChangePreview
    public let items: Set<ChangedItem>
    public let commit: @Sendable () async throws -> Outcome

    public init(
        preview: ChangePreview,
        items: Set<ChangedItem>,
        commit: @escaping @Sendable () async throws -> Outcome
    ) {
        self.preview = preview
        self.items = items
        self.commit = commit
    }

    public func map<Mapped: Sendable>(_ transform: @escaping @Sendable (Outcome) -> Mapped) -> PreparedChange<Mapped> {
        let commit = self.commit
        return PreparedChange<Mapped>(preview: preview, items: items) { transform(try await commit()) }
    }
}
