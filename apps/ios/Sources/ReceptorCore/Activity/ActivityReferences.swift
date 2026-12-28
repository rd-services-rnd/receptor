public struct ActivityReference: Codable, Sendable, Equatable {
    public let seq: Int64
    public let connectionId: String
    public let item: ActivityItem?
    public let linkId: String?
}

public struct ActivityReferencesFile: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = ActivityReferencesFile(references: [], links: [])
    static let limit = 500

    public let references: [ActivityReference]
    public let links: [ActivityLink]

    func adding(_ subject: ActivitySubject, seq: Int64, connectionId: String) -> ActivityReferencesFile {
        let added = ActivityReference(seq: seq, connectionId: connectionId, item: subject.item, linkId: subject.link?.id)
        let newLinks = subject.link.map { link in links.contains { $0.isSame(as: link) } ? [] : [link] } ?? []
        return ActivityReferencesFile(
            references: Array((references + [added]).suffix(Self.limit)),
            links: links + newLinks
        ).droppingUnusedLinks()
    }

    func ending(linkIds: Set<String>, connectionId: String, end: FileLinkEnd) -> ActivityReferencesFile {
        ActivityReferencesFile(references: references, links: links.map { link in
            link.connectionId == connectionId && linkIds.contains(link.id) ? link.ending(end) : link
        })
    }

    func removing(connectionId: String) -> ActivityReferencesFile {
        ActivityReferencesFile(
            references: references.filter { $0.connectionId != connectionId },
            links: links.filter { $0.connectionId != connectionId }
        )
    }

    func findEntry(seq: Int64) -> ActivityEntryItems? {
        guard let reference = references.last(where: { $0.seq == seq }) else {
            return nil
        }
        let link = links.first { $0.id == reference.linkId && $0.connectionId == reference.connectionId }
        return ActivityEntryItems(
            connectionId: reference.connectionId,
            items: reference.item.map { [$0] } ?? listUploaded(through: link),
            link: link
        )
    }

    private func listUploaded(through link: ActivityLink?) -> [ActivityItem] {
        guard let link, link.direction == .upload else {
            return []
        }
        return references.filter { $0.linkId == link.id && $0.connectionId == link.connectionId }.compactMap(\.item)
    }

    private func droppingUnusedLinks() -> ActivityReferencesFile {
        ActivityReferencesFile(references: references, links: links.filter { link in
            references.contains { $0.linkId == link.id && $0.connectionId == link.connectionId }
        })
    }
}

public struct ActivityEntryItems: Sendable, Equatable {
    public let connectionId: String
    public let items: [ActivityItem]
    public let link: ActivityLink?
}

public protocol ActivityReferenceStore: Sendable {
    func find() -> ActivityReferencesFile
    func update(_ change: (ActivityReferencesFile) -> ActivityReferencesFile) -> Bool
}

public struct ActivityReferences: Sendable {
    static let notSavedEvent = "Activity reference not saved"

    private let store: any ActivityReferenceStore
    private let recordFailure: FailureRecorder

    public init(store: any ActivityReferenceStore, recordFailure: @escaping FailureRecorder) {
        self.store = store
        self.recordFailure = recordFailure
    }

    public func add(_ subject: ActivitySubject, to entry: AuditEntry) {
        update { $0.adding(subject, seq: entry.seq, connectionId: entry.actor) }
    }

    public func endLinks(_ ending: FileLinkEnding) {
        update { $0.ending(linkIds: ending.linkIds, connectionId: ending.connectionId, end: ending.end) }
    }

    public func forget(connectionId: String) {
        update { $0.removing(connectionId: connectionId) }
    }

    public func findEntry(seq: Int64) -> ActivityEntryItems? {
        store.find().findEntry(seq: seq)
    }

    private func update(_ change: (ActivityReferencesFile) -> ActivityReferencesFile) {
        if !store.update(change) {
            recordFailure(Self.notSavedEvent)
        }
    }
}
