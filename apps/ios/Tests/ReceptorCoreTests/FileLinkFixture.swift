import Foundation
@testable import ReceptorCore

final class FileLinkTestClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var valueMs: Int64 = 1_000_000

    func nowMs() -> Int64 { lock.withLock { valueMs } }
    func advance(ms: Int64) { lock.withLock { valueMs += ms } }
}

final class FileLinkTestStore: FileLinkStore, @unchecked Sendable {
    private let lock = NSLock()
    private var links = FileLinksFile.empty
    private var isFailing = false

    func find() -> FileLinksFile { lock.withLock { links } }

    func save(_ links: FileLinksFile) -> Bool {
        lock.withLock {
            guard !isFailing else { return false }
            self.links = links
            return true
        }
    }

    func failSaves() { lock.withLock { isFailing = true } }
    func allowSaves() { lock.withLock { isFailing = false } }
}

final class FileLinkTestLog: @unchecked Sendable {
    private let lock = NSLock()
    private var lines: [String] = []

    func append(_ line: String) { lock.withLock { lines.append(line) } }
    func list() -> [String] { lock.withLock { lines } }
}

final class FileLinkTestEndings: @unchecked Sendable {
    private let lock = NSLock()
    private var endings: [FileLinkEnding] = []

    func append(_ ending: FileLinkEnding) { lock.withLock { endings.append(ending) } }
    func list() -> [FileLinkEnding] { lock.withLock { endings } }
}

final class FileLinkTestOwner: @unchecked Sendable {
    private let lock = NSLock()
    private var state = OwnerState(
        hasFinishedWelcome: true,
        pause: .on,
        deviceAbilities: [.files],
        agents: Dictionary(uniqueKeysWithValues: ["c1", "c2"].map {
            ($0, AgentAccess(record: .build(.careful), abilities: [.files], pause: .on))
        })
    )

    func find() -> OwnerState { lock.withLock { state } }
    func save(_ next: OwnerState) { lock.withLock { state = next } }

    func pauseAgent(_ isPaused: Bool = true, connectionId: String = "c1") {
        save(find().planAgentPause(isPaused, connectionId: connectionId, name: "Claude", atMs: 1).after)
    }
}

struct FileLinkFixture {
    static let connections = ["c1", "c2"].map {
        Connection(id: $0, clientId: "app", clientName: "Claude", redirectUri: "http://localhost:5555/callback",
                   grant: "rg_\($0)", createdAt: 0, lastUsedAt: 0, path: .receptorAddress)
    }

    let clock = FileLinkTestClock()
    let store = FileLinkTestStore()
    let log = FileLinkTestLog()
    let endings = FileLinkTestEndings()
    let owner = FileLinkTestOwner()
    let oauth = InMemoryOAuthStore()
    let links: FileLinks

    init() {
        for connection in Self.connections {
            oauth.saveConnection(connection)
            oauth.saveToken(TokenRecord(
                tokenHash: connection.id, kind: .refresh, connectionId: connection.id, resource: "https://phone/mcp", expiresAt: .max
            ))
        }
        links = Self.buildLinks(store: store, clock: clock, owner: owner, oauth: oauth, log: log, endings: endings)
    }

    func restart() -> FileLinks {
        Self.buildLinks(store: store, clock: clock, owner: owner, oauth: oauth, log: log, endings: endings)
    }

    private static func buildLinks(
        store: FileLinkTestStore,
        clock: FileLinkTestClock,
        owner: FileLinkTestOwner,
        oauth: InMemoryOAuthStore,
        log: FileLinkTestLog,
        endings: FileLinkTestEndings
    ) -> FileLinks {
        FileLinks(
            store: store,
            clock: clock,
            ids: SystemIds.build(),
            findRefusal: { owner.find().findLinkRefusal(connectionId: $0) },
            isSignedIn: { oauth.hasCodeOrUnusedRefreshToken(connectionId: $0, nowMs: clock.nowMs()) },
            onEnd: { endings.append($0) },
            recordFailure: { log.append($0) }
        )
    }

    func create(connectionId: String = "c1", isOnce: Bool = false, sizeBytes: Int64 = 5, name: String = "a.txt") throws -> FileLink {
        try links.create(NewFileLink(
            connectionId: connectionId,
            path: "files/\(name)",
            name: name,
            version: FileVersion(sizeBytes: sizeBytes, modifiedMs: 7),
            ttlMs: 1000,
            isOnce: isOnce
        ))
    }

    func createUpload(connectionId: String = "c1", maxBytes: Int64 = 1_000_000) throws -> UploadLink {
        try links.createUpload(NewUploadLink(connectionId: connectionId, folder: "out/inbox", maxBytes: maxBytes, ttlMs: 1000))
    }
}

extension UploadAnswers {
    static var noLinks: UploadAnswers {
        let fixture = FileLinkFixture()
        return UploadAnswers(links: fixture.links, clock: fixture.clock, ports: UploadPorts(
            canReceive: { _ in false },
            save: { _, _ in [] },
            discard: { _, _ in },
            recordUpload: { _, _ in }
        ))
    }
}

extension FileLinkAnswers {
    static var noLinks: FileLinkAnswers {
        FileLinkAnswers(links: FileLinkFixture().links, downloads: RunningDownloads(), ports: FileLinkPorts(
            isHeld: { _ in false },
            canServe: { _ in false },
            open: { _ in nil },
            recordDownload: { _, _ in },
            recordHeldDownload: { _ in },
            askToKeepOpen: { _ in }
        ))
    }
}
