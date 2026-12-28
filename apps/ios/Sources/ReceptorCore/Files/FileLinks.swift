import Foundation

public protocol FileLinkStore: Sendable {
    func find() -> FileLinksFile
    func save(_ links: FileLinksFile) -> Bool
}

public enum FileLinkTarget: Sendable, Equatable {
    case all
    case id(prefix: String)
}

public struct NewFileLink: Sendable, Equatable {
    public let connectionId: String
    public let path: String
    public let name: String
    public let version: FileVersion
    public let ttlMs: Int64
    public let isOnce: Bool

    public init(connectionId: String, path: String, name: String, version: FileVersion, ttlMs: Int64, isOnce: Bool) {
        self.connectionId = connectionId
        self.path = path
        self.name = name
        self.version = version
        self.ttlMs = ttlMs
        self.isOnce = isOnce
    }
}

public struct FileLinkEnding: Sendable, Equatable {
    public let linkIds: Set<String>
    public let connectionId: String
    public let end: FileLinkEnd
}

public struct NewUploadLink: Sendable, Equatable {
    public let connectionId: String
    public let folder: String
    public let maxBytes: Int64
    public let ttlMs: Int64

    public init(connectionId: String, folder: String, maxBytes: Int64, ttlMs: Int64) {
        self.connectionId = connectionId
        self.folder = folder
        self.maxBytes = maxBytes
        self.ttlMs = ttlMs
    }
}

public final class FileLinks: @unchecked Sendable {
    public static let notSavedMessage = "Receptor couldn't save the link."
    public static let notEndedMessage = "Receptor couldn't end the link."
    static let useNotSavedEvent = "Used file link not saved"
    static let endNotSavedEvent = "Ended file link not saved"

    private let store: any FileLinkStore
    private let clock: any Clock
    private let ids: Ids
    let findRefusal: @Sendable (_ connectionId: String) -> IosGateRefusal?
    private let isSignedIn: @Sendable (_ connectionId: String) -> Bool
    private let onEnd: @Sendable (FileLinkEnding) -> Void
    private let recordFailure: FailureRecorder
    private let lock = NSLock()
    private var stored: FileLinksFile
    private var claimedTokens: Set<String> = []
    private var isSaveOwed = false

    public init(
        store: any FileLinkStore,
        clock: any Clock,
        ids: Ids,
        findRefusal: @escaping @Sendable (_ connectionId: String) -> IosGateRefusal?,
        isSignedIn: @escaping @Sendable (_ connectionId: String) -> Bool,
        onEnd: @escaping @Sendable (FileLinkEnding) -> Void,
        recordFailure: @escaping FailureRecorder
    ) {
        self.store = store
        self.clock = clock
        self.ids = ids
        self.findRefusal = findRefusal
        self.isSignedIn = isSignedIn
        self.onEnd = onEnd
        self.recordFailure = recordFailure
        stored = store.find()
    }

    public func create(_ new: NewFileLink) throws -> FileLink {
        try lock.withLock {
            try requireCanCreate(connectionId: new.connectionId)
            let link = FileLink(
                token: ids.token(bytes: FileLink.tokenBytes),
                connectionId: new.connectionId,
                path: new.path,
                name: new.name,
                version: new.version,
                expiresAtMs: clock.nowMs() + new.ttlMs,
                isOnce: new.isOnce
            )
            let live = listUnexpired()
            try saveNew(FileLinksFile(links: live.links + [link], uploads: live.uploads))
            return link
        }
    }

    public func createUpload(_ new: NewUploadLink) throws -> UploadLink {
        try lock.withLock {
            try requireCanCreate(connectionId: new.connectionId)
            let link = UploadLink(
                token: ids.token(bytes: FileLink.tokenBytes),
                connectionId: new.connectionId,
                folder: new.folder,
                maxBytes: new.maxBytes,
                expiresAtMs: clock.nowMs() + new.ttlMs
            )
            let live = listUnexpired()
            try saveNew(FileLinksFile(links: live.links, uploads: live.uploads + [link]))
            return link
        }
    }

    public func findDownloadable(token: String) -> FileLink? {
        lock.withLock {
            listUnexpired().links.first { $0.token == token && !claimedTokens.contains(token) }
        }
    }

    func isEnded(_ link: FileLink) -> Bool {
        lock.withLock { !stored.links.contains { $0.token == link.token } }
    }

    public func claim(token: String) -> Bool {
        lock.withLock {
            guard let link = listUnexpired().links.first(where: { $0.token == token }), !claimedTokens.contains(token) else {
                return false
            }
            if link.isOnce {
                claimedTokens.insert(token)
            }
            return true
        }
    }

    public func finish(_ link: FileLink, isSent: Bool) {
        lock.withLock {
            claimedTokens.remove(link.token)
            guard link.isOnce, isSent else {
                return
            }
            endUsed(link)
        }
    }

    public func findUploadable(token: String) -> UploadLink? {
        lock.withLock { listUnexpired().uploads.first { $0.token == token } }
    }

    public func claimUpload(_ link: UploadLink) -> Bool {
        lock.withLock {
            guard listUnexpired().uploads.contains(link), findRefusal(link.connectionId) == nil else {
                return false
            }
            endUsed(link)
            return true
        }
    }

    public func listLive() -> [FileLink] {
        lock.withLock { listUnexpired().links }
    }

    public func listLive(connectionId: String) -> [FileLink] {
        Array(listLive().filter { $0.connectionId == connectionId }.reversed())
    }

    public func listLiveUploads(connectionId: String) -> [UploadLink] {
        Array(lock.withLock { listUnexpired().uploads }.filter { $0.connectionId == connectionId }.reversed())
    }

    public func findUrl(id: String, connectionId: String, address: FileLinkAddress) -> String? {
        if let link = listLive(connectionId: connectionId).first(where: { $0.id == id }) {
            return link.buildUrl(origin: address.origin, route: address.route)
        }
        return listLiveUploads(connectionId: connectionId).first { $0.id == id }?.buildUrl(address)
    }

    public func isLive(id: String, connectionId: String) -> Bool {
        listLive(connectionId: connectionId).contains { $0.id == id }
            || listLiveUploads(connectionId: connectionId).contains { $0.id == id }
    }

    func listLiveConnectionIds() -> Set<String> {
        lock.withLock {
            let live = listUnexpired()
            return Set(live.links.map(\.connectionId) + live.uploads.map(\.connectionId))
        }
    }

    public func revoke(_ target: FileLinkTarget, connectionId: String, by cause: FileLinkEndCause) throws -> Int {
        try lock.withLock {
            let live = listUnexpired()
            let ended = live.filter { Self.isMatch($0, target: target, connectionId: connectionId) }
            guard ended.count > 0 else {
                return 0
            }
            end(ended, connectionId: connectionId, cause: cause)
            guard saveEnds() else {
                throw Reasons.fail(.failed, Self.notEndedMessage)
            }
            return ended.count
        }
    }

    @discardableResult
    public func endAll(connectionId: String) -> Bool {
        lock.withLock {
            let ended = listUnexpired().filter { $0.connectionId == connectionId }
            guard ended.count > 0 else {
                return false
            }
            end(ended, connectionId: connectionId, cause: .access)
            if !saveEnds() {
                recordFailure(Self.endNotSavedEvent)
            }
            return true
        }
    }

    func saveOwedEnds() {
        lock.withLock {
            if isSaveOwed, !saveEnds() {
                recordFailure(Self.endNotSavedEvent)
            }
        }
    }

    private func saveEnds() -> Bool {
        isSaveOwed = !store.save(listUnexpired())
        return !isSaveOwed
    }

    private func requireCanCreate(connectionId: String) throws {
        if let refusal = findRefusal(connectionId) {
            throw refusal
        }
        guard isSignedIn(connectionId) else {
            throw Reasons.fail(.failed, Self.notSavedMessage)
        }
    }

    private func saveNew(_ next: FileLinksFile) throws {
        guard store.save(next) else {
            throw Reasons.fail(.failed, Self.notSavedMessage)
        }
        isSaveOwed = false
        stored = next
    }

    private func end(_ ended: FileLinksFile, connectionId: String, cause: FileLinkEndCause) {
        let tokens = Set(ended.listAll().map(\.token))
        stored = stored.filter { !tokens.contains($0.token) }
        onEnd(FileLinkEnding(
            linkIds: Set(ended.listAll().map(\.id)),
            connectionId: connectionId,
            end: FileLinkEnd(cause: cause, atMs: clock.nowMs())
        ))
    }

    private func endUsed(_ link: any AgentLink) {
        end(stored.filter { $0.token == link.token }, connectionId: link.connectionId, cause: .used)
        if !saveEnds() {
            recordFailure(Self.useNotSavedEvent)
        }
    }

    private func listUnexpired() -> FileLinksFile {
        let nowMs = clock.nowMs()
        return stored.filter { $0.expiresAtMs > nowMs }
    }

    private static func isMatch(_ link: any AgentLink, target: FileLinkTarget, connectionId: String) -> Bool {
        guard link.connectionId == connectionId else {
            return false
        }
        switch target {
        case .all: return true
        case .id(let prefix): return link.token.hasPrefix(prefix)
        }
    }
}
