import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
import UIKit
@testable import Receptor

struct HealthStorageTests {
    private static let key = HealthOwners.buildKey(.weight, id: "w1")

    @Test func aSavedFileIsKeptOutOfBackups() throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let path = try fixture.roots.scopedRoots(to: "c1").writeHealth(Data("82.4 kg".utf8), named: "a.tsv")
        let file = fixture.root.appending(path: "out/c1/health/a.tsv")

        #expect(path == "out/health/a.tsv")
        #expect(try file.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup == true)
        #expect(try file.deletingLastPathComponent().resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup == true)
    }

    @Test func filesGoAfterADayOrWhenAccessEnds() throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        for agent in ["c1", "c2"] {
            _ = try fixture.roots.scopedRoots(to: agent).writeHealth(Data("1".utf8), named: "a.tsv")
        }
        try fixture.write("kept", at: "out/c2/notes.txt")
        let files = HealthFiles(outUrl: fixture.root.appending(path: "out"))
        let nowMs = SystemClock().nowMs()
        func isThere(_ path: String) -> Bool {
            FileManager.default.fileExists(atPath: fixture.root.appending(path: path).path(percentEncoded: false))
        }

        files.sweep(OwnerFixture.buildState(), nowMs: nowMs)
        #expect(isThere("out/c1/health/a.tsv"))
        #expect(!isThere("out/c2/health"))
        #expect(isThere("out/c2/notes.txt"))

        files.sweep(OwnerFixture.buildState(), nowMs: nowMs + HealthFiles.keepMs + 60_000)
        #expect(!isThere("out/c1/health/a.tsv"))

        _ = try fixture.roots.scopedRoots(to: "c1").writeHealth(Data("1".utf8), named: "b.tsv")
        files.sweep(OwnerFixture.buildState(healthConsent: nil), nowMs: nowMs)
        #expect(!isThere("out/c1/health"))
    }

    private struct EmptyHost: ToolHost {
        func tools(principal: Principal) -> [ToolDef] {
            []
        }

        func call(name: String, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
            ToolResult(content: [])
        }
    }

    private func buildOldFile(_ fixture: FileRootsFixture) throws -> (sweep: HealthFileSweep, url: URL) {
        _ = try fixture.roots.scopedRoots(to: "c1").writeHealth(Data("1".utf8), named: "old.tsv")
        let laterMs = SystemClock().nowMs() + HealthFiles.keepMs + 60_000
        let sweep = HealthFileSweep(
            files: HealthFiles(outUrl: fixture.root.appending(path: "out")),
            readState: { OwnerFixture.buildState() },
            clock: FixedClock(nowValueMs: laterMs)
        )
        return (sweep, fixture.root.appending(path: "out/c1/health/old.tsv"))
    }

    @MainActor
    @Test func anOldFileGoesWhenReceptorComesToTheFront() throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let (sweep, url) = try buildOldFile(fixture)
        let centre = NotificationCenter()
        sweep.watchForeground(centre)
        #expect(FileManager.default.fileExists(atPath: url.path(percentEncoded: false)))

        centre.post(name: UIApplication.didBecomeActiveNotification, object: nil)
        #expect(!FileManager.default.fileExists(atPath: url.path(percentEncoded: false)))
    }

    @Test(arguments: [McpToolName.exec, .view])
    func anOldFileGoesBeforeAnAgentsNextCall(tool: McpToolName) async throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let (sweep, url) = try buildOldFile(fixture)
        let host = HealthSweepingHost(host: EmptyHost(), sweep: sweep)

        _ = try await host.call(name: tool.rawValue, arguments: [:], context: OwnerFixture.buildContext())
        #expect(!FileManager.default.fileExists(atPath: url.path(percentEncoded: false)))
    }

    @Test func healthFilesAndTheFolderHoldingThemAreNeverShared() throws {
        let fixture = try FileRootsFixture()
        defer { fixture.delete() }
        let roots = try fixture.roots.scopedRoots(to: "c1")
        try fixture.write("plain", at: "out/c1/notes.txt")
        let healthFiles = try #require(roots.healthFiles)
        func check(_ path: String) throws {
            try healthFiles.requireNoHealth(at: try #require(roots.findLocation(path)).url)
        }
        try check("out")
        _ = try roots.writeHealth(Data("1".utf8), named: "a.tsv")

        for path in ["out/health/a.tsv", "out/health", "out/HEALTH/a.tsv", "out/./health/a.tsv", "out"] {
            #expect(throws: HealthFiles.refusal) { try check(path) }
        }
        try check("out/notes.txt")
        try check("files")
    }

    @Test func ownershipSurvivesARestartAndHoldsNoValue() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        try FileHealthOwnerStore(folder: temporary.folder).update { try $0.claiming([Self.key], for: "c1") }
        let reopened = FileHealthOwnerStore(folder: temporary.folder)
        let text = try String(contentsOf: temporary.folder.fileUrl(.healthOwners), encoding: .utf8)

        #expect(try reopened.find().findOwner(Self.key) == "c1")
        #expect(!text.contains("w1") && !text.contains("weight"))

        reopened.removeConnection("c1")
        #expect(try reopened.find() == .none)
    }

    @Test func anUnreadableOwnerFileIsRefusedAndNeverReplaced() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let url = temporary.folder.fileUrl(.healthOwners)
        try Data("not json".utf8).write(to: url)
        let store = FileHealthOwnerStore(folder: temporary.folder)

        #expect(throws: CommandFailure.self) { try store.find() }
        #expect(throws: CommandFailure.self) { try store.update { $0 } }
        #expect(try Data(contentsOf: url) == Data("not json".utf8))
    }
}
