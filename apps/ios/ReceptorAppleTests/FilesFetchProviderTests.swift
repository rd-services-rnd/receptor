import Foundation
import ReceptorCore
import Testing
@testable import Receptor

private struct FolderTransferClient: DeviceTransferClient {
    let folder: URL
    let source: String
    let encodedName: String

    struct BindRefused: Error {}

    func bind(origin: String, url: String, device: DeviceSet.Handle, proof: DeviceTransfer.Proof) async throws -> DeviceTransfer.Link {
        throw BindRefused()
    }

    func fetch<Saved: Sendable>(
        _ link: DeviceTransfer.Link,
        proof: DeviceTransfer.Proof,
        save: @Sendable (DeviceTransfer.FileInfo, URL) async throws -> Saved
    ) async throws -> Saved {
        let download = folder.appending(path: UUID().uuidString)
        try Data("fetched".utf8).write(to: download)
        let info = try #require(DeviceTransfer.FileInfo.find(source: source, encoded: encodedName))
        return try await save(info, download)
    }
}

struct FilesFetchProviderTests {
    private static let origin = "https://mcp.receptor.sh"
    private static let link = "\(origin)/f/device.\(String(repeating: "t", count: 40))"

    private func build(_ fixture: FileRootsFixture, audit: AuditLog, sessions: AgentSessions, references: ActivityReferences = .buildInMemory()) -> FilesFetchProvider {
        FilesFetchProvider(
            roots: fixture.roots,
            fetch: FilesFetchRun(
                sessions: sessions,
                client: FolderTransferClient(folder: fixture.root, source: "tablet", encodedName: "photo.jpg"),
                recordInputFailure: { _ in }
            ),
            findOrigin: { Self.origin },
            audit: audit,
            references: references,
            environment: CapabilityFixture.buildEnvironment(files: fixture.roots)
        )
    }

    private func buildSessions() throws -> AgentSessions {
        let sessions = AgentSessions(instanceId: "instance")
        let proof = try #require(DeviceTransfer.Proof.find(String(repeating: "p", count: 40)))
        sessions.saveTransferProof(proof, connectionId: CapabilityFixture.caller.connectionId)
        return sessions
    }

    @Test func aFetchedFileLandsInTheAgentsInboxOnceAndIsRecorded() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))
        let references = ActivityReferences.buildInMemory()
        let provider = build(fixture, audit: audit, sessions: try buildSessions(), references: references)

        let first = try await CapabilityFixture.run(provider, ["files", "fetch", Self.link, "--json"])
        let second = try await CapabilityFixture.run(provider, ["files", "fetch", Self.link])

        #expect(first.exitCode == .ok)
        #expect(first.output.contains("\"path\":\"out/inbox/photo.jpg\""))
        #expect(first.output.contains("\"source\":\"tablet\""))
        let saved = fixture.root.appending(path: "out/c1/inbox/photo.jpg")
        #expect(try String(contentsOf: saved, encoding: .utf8) == "fetched")
        #expect(second.exitCode == .unavailable)
        #expect(second.output.contains(FilesFetchRun.downloadFailedMessage))
        let entries = audit.recent(limit: 2).map { "\($0.action) \($0.detail) \($0.outcome)" }
        #expect(Set(entries) == ["files.fetch tablet ok", "files.fetch tablet failed"])
        let received = try #require(audit.recent(limit: 2).first { $0.outcome == AuditLog.okOutcome })
        guard case .file("out/inbox/photo.jpg", _)? = references.findEntry(seq: received.seq)?.items.first else {
            Issue.record("The received file was not kept")
            return
        }
    }

    @Test func aFolderOutsideTheAgentsOutFolderIsRefusedBeforeFetching() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        try FileManager.default.createDirectory(at: fixture.root.appending(path: "out/c1"), withIntermediateDirectories: true)
        try FileManager.default.createSymbolicLink(
            at: fixture.root.appending(path: "out/c1/escape"),
            withDestinationURL: fixture.root.appending(path: "files")
        )
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))
        let provider = build(fixture, audit: audit, sessions: try buildSessions())

        let outcome = try await CapabilityFixture.run(provider, ["files", "fetch", Self.link, "--to", "out/escape"])

        #expect(outcome.exitCode == .failed)
        #expect(outcome.output.contains(FilesFetchInput.foreignFolderMessage))
        #expect(audit.recent(limit: 1).isEmpty)
    }

    @Test func aLinkFromAnotherAddressIsAUsageError() async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))
        let provider = build(fixture, audit: audit, sessions: try buildSessions())

        let outcome = try await CapabilityFixture.run(provider, ["files", "fetch", "https://evil.example/f/device.\(String(repeating: "t", count: 40))"])

        #expect(outcome.exitCode == .usage)
        #expect(outcome.output.contains(FilesFetchInput.foreignLinkMessage))
    }
}
