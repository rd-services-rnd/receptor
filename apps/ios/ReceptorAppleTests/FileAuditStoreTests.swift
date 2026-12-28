import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct FileAuditStoreTests {
    @Test func chainSurvivesReloadAndVerifies() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let clock = SteppingClock(startMs: 1_000)
        let firstLog = AuditLog(store: FileAuditStore(folder: temporary.folder), clock: clock)
        firstLog.record(actor: "system", action: "app.start", detail: "")
        firstLog.record(actor: "c1", action: "cmd", detail: "receptor status")

        let reloaded = FileAuditStore(folder: temporary.folder)
        let secondLog = AuditLog(store: reloaded, clock: clock)
        let third = secondLog.record(actor: "c2", action: "cmd", detail: "line\nbreak \"quoted\"")

        #expect(third.seq == 3)
        let verification = AuditLog(store: FileAuditStore(folder: temporary.folder), clock: clock).verify()
        #expect(verification == AuditVerification(isOk: true, entries: 3, firstBadSeq: nil))
        #expect(secondLog.isFromGenesis())
    }

    @Test func reloadKeepsOrderAndFiltersByActor() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let log = AuditLog(store: FileAuditStore(folder: temporary.folder), clock: SteppingClock(startMs: 0))
        log.record(actor: "a", action: "one", detail: "")
        log.record(actor: "b", action: "two", detail: "")
        log.record(actor: "a", action: "three", detail: "")

        let store = FileAuditStore(folder: temporary.folder)
        #expect(store.findFirst()?.action == "one")
        #expect(store.findLast()?.action == "three")
        #expect(store.listRecent(limit: 5, actor: "a").map(\.action) == ["three", "one"])
        #expect(store.listRecent(limit: 2, actor: nil).map(\.action) == ["three", "two"])
        #expect(store.listRecent(limit: 0, actor: nil).isEmpty)
        #expect(store.listAll().map(\.seq) == [1, 2, 3])
    }

    @Test func partialLastLineIsSkippedAndNextAppendStartsOnItsOwnLine() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let clock = SteppingClock(startMs: 0)
        let log = AuditLog(store: FileAuditStore(folder: temporary.folder), clock: clock)
        log.record(actor: "a", action: "one", detail: "")
        let fileUrl = temporary.folder.fileUrl(.audit)
        let handle = try FileHandle(forWritingTo: fileUrl)
        try handle.seekToEnd()
        try handle.write(contentsOf: Data("{\"seq\":2,\"ts\"".utf8))
        try handle.close()

        let reloaded = FileAuditStore(folder: temporary.folder)
        #expect(reloaded.listAll().count == 1)
        AuditLog(store: reloaded, clock: clock).record(actor: "a", action: "two", detail: "")

        let entries = FileAuditStore(folder: temporary.folder).listAll()
        #expect(entries.map(\.action) == ["one", "two"])
        #expect(AuditLog(store: FileAuditStore(folder: temporary.folder), clock: clock).verify().isOk)
    }

    @Test func tamperedLineFailsVerificationAfterReload() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let clock = SteppingClock(startMs: 0)
        let log = AuditLog(store: FileAuditStore(folder: temporary.folder), clock: clock)
        log.record(actor: "a", action: "one", detail: "kept")
        log.record(actor: "a", action: "two", detail: "kept")
        let fileUrl = temporary.folder.fileUrl(.audit)
        let text = try String(contentsOf: fileUrl, encoding: .utf8)
        try Data(text.replacingOccurrences(of: "\"action\":\"two\"", with: "\"action\":\"edited\"").utf8)
            .write(to: fileUrl)

        let verification = AuditLog(store: FileAuditStore(folder: temporary.folder), clock: clock).verify()
        #expect(verification == AuditVerification(isOk: false, entries: 2, firstBadSeq: 2))
    }
}
