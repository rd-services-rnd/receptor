import Foundation

public enum HealthChangeResult: Sendable, Equatable {
    case written(type: HealthType, ids: [String], note: String?)
    case deleted(count: Int)
}

public enum HealthSaveNote {
    public static let waitsForUnlock = "Saved while the phone was locked. It appears in Apple Health after the next unlock."
    public static let oldMayRemain = "Saved, but Receptor couldn't check that the old version is gone from Apple Health. "
        + "Changing or deleting the same id checks again."

    static func find(state: HealthSaveState, isOldGone: Bool) -> String? {
        let notes = [state == .savedUntilUnlock ? waitsForUnlock : nil, isOldGone ? nil : oldMayRemain].compactMap { $0 }
        return notes.isEmpty ? nil : notes.joined(separator: " ")
    }
}

public struct HealthChanges: Sendable {
    private static let noun = "entry in Apple Health"

    private let store: any HealthEntryStoring
    private let owners: any HealthOwnerStoring
    private let time: HealthTimes
    private let text: ItemTimeText
    private let connectionId: String
    private let ownerName: String

    public init(
        store: any HealthEntryStoring,
        owners: any HealthOwnerStoring,
        time: HealthTimes,
        text: ItemTimeText,
        connectionId: String,
        ownerName: String
    ) {
        self.store = store
        self.owners = owners
        self.time = time
        self.text = text
        self.connectionId = connectionId
        self.ownerName = ownerName
    }

    public func prepare(_ call: IosCommandCall) async throws -> PreparedChange<HealthChangeResult> {
        do {
            return call.command == .healthDelete ? try await prepareDelete(call.args) : try await prepareWrite(call)
        } catch {
            throw HealthAccessCheck.toFailure(error, ownerName: ownerName)
        }
    }

    private func prepareWrite(_ call: IosCommandCall) async throws -> PreparedChange<HealthChangeResult> {
        let drafts = try HealthWriteInput.parse(call, time: time)
        let type = drafts[0].entry.body.type
        guard drafts.allSatisfy({ store.canSave($0.entry) }) else {
            throw Reasons.fail(
                .unavailable,
                "Apple Health doesn't let Receptor add \(type.noun).",
                hint: "\(ownerName) can allow it in Settings, under Privacy & Security, Health, Receptor."
            )
        }
        let keys = drafts.map(\.key)
        let known = try owners.find()
        _ = try known.claiming(keys, for: connectionId)
        let before = try await findStored(type, keys: keys, known: known)
        let items = drafts.map { HealthPreview.Item(before: before[$0.key], after: $0.entry) }
        guard items.contains(where: { $0.before != $0.after }) else {
            throw Reasons.fail(.failed, "Apple Health already has those values. Nothing was done.")
        }
        let preview = HealthPreview(time: text).buildWrite(items, type: type)
        return PreparedChange(preview: preview, items: Self.buildItems(keys)) {
            try await commit {
                let current = try await listStored(type, keys: keys)
                try ChangeCheck.requireSame(current, approved: before, noun: Self.noun)
                try owners.update { try $0.claiming(keys, for: connectionId) }
                let version = time.nowMs
                let state = try await store.save(drafts.map { HealthStoredEntry(key: $0.key, entry: $0.entry) }, version: version)
                let isOldGone = before.isEmpty ? true : await store.removeOlder(type, keys: Set(before.keys), version: version)
                let note = HealthSaveNote.find(state: state, isOldGone: isOldGone)
                return .written(type: type, ids: drafts.map(\.id), note: note)
            }
        }
    }

    private func findStored(_ type: HealthType, keys: [String], known: HealthOwners) async throws -> [String: HealthEntry] {
        let hasOwned = keys.contains { known.findOwner($0) != nil }
        let stored: [String: HealthEntry]
        do {
            stored = try await listStored(type, keys: keys)
        } catch HealthSourceFailure.locked where !hasOwned {
            return [:]
        }
        guard stored.keys.allSatisfy({ known.findOwner($0) == connectionId }) else {
            throw HealthOwners.buildForeign()
        }
        return stored
    }

    private func listStored(_ type: HealthType, keys: [String]) async throws -> [String: HealthEntry] {
        let entries = try await store.listOwnEntries(type, keys: Set(keys))
        return Dictionary(entries.map { ($0.key, $0.entry) }, uniquingKeysWith: { first, _ in first })
    }

    private func prepareDelete(_ args: ParsedArgs) async throws -> PreparedChange<HealthChangeResult> {
        let type = try HealthType.parseWritable(try args.getPositional(at: 0, label: "record type"))
        let known = try owners.find()
        let approved = try await listMatches(args, type: type)
            .filter { known.findOwner($0.key) == connectionId }
            .sorted { ($0.entry.startMs, $0.key) < ($1.entry.startMs, $1.key) }
        guard !approved.isEmpty else {
            throw Reasons.fail(
                .notFound,
                "0 entries match; nothing deleted.",
                hint: "Only entries this connection added can be deleted here."
            )
        }
        guard approved.count <= HealthWriteInput.maxRecords else {
            throw UsageError(
                "\(approved.count) entries match; at most \(HealthWriteInput.maxRecords) can be deleted in one call, "
                    + "so the owner can see every one. Use a shorter time."
            )
        }
        let keys = approved.map(\.key)
        let preview = HealthPreview(time: text).buildDelete(approved.map(\.entry), type: type)
        return PreparedChange(preview: preview, items: Self.buildItems(keys)) {
            try await commit {
                let current = try await listStored(type, keys: keys)
                let expected = Dictionary(approved.map { ($0.key, $0.entry) }, uniquingKeysWith: { first, _ in first })
                try ChangeCheck.requireSame(current, approved: expected, noun: Self.noun)
                try await store.delete(type, keys: Set(keys))
                try owners.update { $0.removing(Set(keys)) }
                return .deleted(count: keys.count)
            }
        }
    }

    private func listMatches(_ args: ParsedArgs, type: HealthType) async throws -> [HealthStoredEntry] {
        let ids = args.listAll("id")
        guard ids.isEmpty else {
            return try await store.listOwnEntries(type, keys: Set(ids.map {
                HealthOwners.buildKey(type, id: $0.trimmingCharacters(in: .whitespacesAndNewlines))
            }))
        }
        guard let since = args.findOpt("since") else {
            throw UsageError("give --id (repeatable) or --since and --until")
        }
        let startMs = try time.parse(since, option: "since")
        let endMs = try args.findOpt("until").map { try time.parseUntil($0, option: "until") } ?? time.nowMs
        guard endMs > startMs else {
            throw UsageError("--until is before --since")
        }
        return try await store.listOwnEntries(type, range: HealthRange(startMs: startMs, endMs: endMs))
    }

    private static func buildItems(_ keys: [String]) -> Set<ChangedItem> {
        Set(keys.map { ChangedItem(noun: noun, id: $0) })
    }

    private func commit(_ body: () async throws -> HealthChangeResult) async throws -> HealthChangeResult {
        do {
            return try await body()
        } catch {
            throw HealthAccessCheck.toFailure(error, ownerName: ownerName)
        }
    }
}
