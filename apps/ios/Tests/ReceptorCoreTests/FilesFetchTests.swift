import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private struct FakeTransferClient: DeviceTransferClient {
    let info: DeviceTransfer.FileInfo?
    let seen: FetchLog

    func bind(origin: String, url: String, device: DeviceSet.Handle, proof: DeviceTransfer.Proof) async throws -> DeviceTransfer.Link {
        throw FakeTransferError.unavailable
    }

    func fetch<Saved: Sendable>(
        _ link: DeviceTransfer.Link,
        proof: DeviceTransfer.Proof,
        save: @Sendable (DeviceTransfer.FileInfo, URL) async throws -> Saved
    ) async throws -> Saved {
        seen.append("fetch \(proof.value.prefix(4))")
        guard let info else {
            throw FakeTransferError.unavailable
        }
        return try await save(info, URL(fileURLWithPath: "/tmp/download"))
    }
}

private enum FakeTransferError: Error {
    case unavailable
    case exists
}

private final class FetchLog: @unchecked Sendable {
    private let lock = NSLock()
    private var lines: [String] = []

    func append(_ line: String) { lock.withLock { lines.append(line) } }
    func list() -> [String] { lock.withLock { lines } }
}

@Suite("Files fetch") struct FilesFetchTests {
    private static let origin = "https://mcp.receptor.sh"
    private static let link = "\(origin)/f/device.\(String(repeating: "t", count: 40))"
    private static let proof = String(repeating: "p", count: 40)

    private static func parse(_ argv: [String], origin: String? = origin) throws -> FilesFetchInput {
        try FilesFetchInput.parse(try IosCommandCall.parse(argv: ["files", "fetch"] + argv), origin: origin)
    }

    private static func buildRun(_ info: DeviceTransfer.FileInfo?, sessions: AgentSessions, log: FetchLog) -> FilesFetchRun {
        FilesFetchRun(sessions: sessions, client: FakeTransferClient(info: info, seen: log), recordInputFailure: { log.append("log \($0)") })
    }

    @Test("Files fetch saves into out/inbox unless --to names a folder in out/")
    func folders() throws {
        #expect(try Self.parse([Self.link]).folder == "out/inbox")
        #expect(try Self.parse([Self.link, "--to", "out/photos"]).folder == "out/photos")
        #expect(try Self.parse([Self.link, "--to", "photos/new"]).folder == "out/photos/new")
        #expect(try Self.parse([Self.link, "--to", "~/inbox"]).folder == "out/inbox")
        #expect(try Self.parse([Self.link]).buildFilePath(name: "a.jpg") == "out/inbox/a.jpg")
        for outside in ["../x", "out/../files", "/etc"] {
            #expect(throws: Reasons.fail(.failed, FilesFetchInput.foreignFolderMessage), "\(outside)") {
                try Self.parse([Self.link, "--to", outside])
            }
        }
    }

    @Test("Files fetch takes one link from this address and at most one --to")
    func usage() throws {
        #expect(throws: UsageError(FilesFetchInput.usageMessage)) {
            try Self.parse([Self.link, "--to", "a", "--to", "b"])
        }
        #expect(throws: IosCommandUsageError.self) {
            try Self.parse([Self.link, Self.link])
        }
        for foreign in ["https://evil.example/f/device.\(String(repeating: "t", count: 40))", "\(Self.origin)/f/abc/photo.jpg"] {
            #expect(throws: UsageError(FilesFetchInput.foreignLinkMessage)) {
                try Self.parse([foreign])
            }
        }
        #expect(throws: UsageError(FilesFetchInput.foreignLinkMessage)) {
            try Self.parse([Self.link], origin: nil)
        }
    }

    @Test("Without a transfer proof from the device set nothing is fetched")
    func needsProof() async throws {
        let log = FetchLog()
        let run = Self.buildRun(DeviceTransfer.FileInfo.find(source: "tablet", encoded: "a.jpg"), sessions: AgentSessions(instanceId: "i"), log: log)
        await #expect(throws: Reasons.fail(.unavailable, FilesFetchRun.throughSetMessage)) {
            try await run.run(try Self.parse([Self.link]), connectionId: "c", saveNewFile: { _, path in path }, recordFetch: { _, _, _ in })
        }
        #expect(log.list().isEmpty)
    }

    @Test("A fetched file marks the session before it is saved and records the source")
    func savesAndRecords() async throws {
        let log = FetchLog()
        let sessions = AgentSessions(instanceId: "i")
        sessions.saveTransferProof(try #require(DeviceTransfer.Proof.find(Self.proof)), connectionId: "c")
        let run = Self.buildRun(DeviceTransfer.FileInfo.find(source: "tablet", encoded: "a%20b.jpg"), sessions: sessions, log: log)
        let fetched = try await run.run(
            try Self.parse([Self.link]),
            connectionId: "c",
            saveNewFile: { _, path in
                log.append("save \(path) tainted=\(sessions.isTainted(connectionId: "c"))")
                return path
            },
            recordFetch: { source, outcome, path in log.append("record \(source) \(outcome) \(path ?? "nothing")") }
        )
        #expect(fetched == FilesFetched(path: "out/inbox/a b.jpg", source: try #require(DeviceSet.Handle.find("tablet"))))
        #expect(log.list() == ["fetch pppp", "save out/inbox/a b.jpg tainted=true", "record tablet ok out/inbox/a b.jpg"])
        #expect(sessions.findWarning(connectionId: "c", clientName: "beta") == "beta has just opened a file that may hold other people's words")
        #expect(OwnerAuditAction.filesFetch.key == DeviceSetsConstants.fetchAuditAction)
        #expect(IosCommand.filesFetch.name == DeviceSetsConstants.fetchCommand)
    }

    @Test("An existing file or a failed download records failure and reports it plainly")
    func failures() async throws {
        let log = FetchLog()
        let sessions = AgentSessions(instanceId: "i")
        sessions.saveTransferProof(try #require(DeviceTransfer.Proof.find(Self.proof)), connectionId: "c")
        let unavailable = Reasons.fail(.unavailable, FilesFetchRun.downloadFailedMessage)
        let existing = Self.buildRun(DeviceTransfer.FileInfo.find(source: "tablet", encoded: "a.jpg"), sessions: sessions, log: log)
        await #expect(throws: unavailable) {
            try await existing.run(
                try Self.parse([Self.link]),
                connectionId: "c",
                saveNewFile: { _, _ in throw FakeTransferError.exists },
                recordFetch: { source, outcome, path in log.append("record \(source) \(outcome) \(path ?? "nothing")") }
            )
        }
        let refused = Self.buildRun(nil, sessions: sessions, log: log)
        await #expect(throws: unavailable) {
            try await refused.run(
                try Self.parse([Self.link]),
                connectionId: "c",
                saveNewFile: { _, path in path },
                recordFetch: { source, outcome, path in log.append("record \(source) \(outcome) \(path ?? "nothing")") }
            )
        }
        #expect(log.list() == [
            "fetch pppp", "record tablet failed nothing", "log Device download failed",
            "fetch pppp", "log Device download failed",
        ])
    }
}
