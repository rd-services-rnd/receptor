import Foundation
import Testing
@testable import ReceptorCore

private final class ReferenceTestStore: ActivityReferenceStore, @unchecked Sendable {
    private let lock = NSLock()
    private var file = ActivityReferencesFile.empty
    var isFailing = false

    func find() -> ActivityReferencesFile { lock.withLock { file } }

    func update(_ change: (ActivityReferencesFile) -> ActivityReferencesFile) -> Bool {
        lock.withLock {
            guard !isFailing else { return false }
            file = change(file)
            return true
        }
    }
}

@Suite("Activity references") struct ActivityReferencesTests {
    private let store = ReferenceTestStore()
    private let log = FileLinkTestLog()
    private let fixture = FileLinkFixture()
    private let audit = AuditLog(store: InMemoryAuditStore(), clock: FileLinkTestClock())

    private var references: ActivityReferences {
        let log = self.log
        return ActivityReferences(store: store, recordFailure: { log.append($0) })
    }

    private func record(_ subject: ActivitySubject, connectionId: String = "c1") -> Int64 {
        let entry = audit.record(actor: connectionId, action: OwnerAuditAction.cmd.key, detail: "")
        references.add(subject, to: entry)
        return entry.seq
    }

    @Test("A shared file's entry finds the file and the link")
    func sharedFile() throws {
        let link = try fixture.create()
        let seq = record(.build(link))

        let entry = try #require(references.findEntry(seq: seq))
        #expect(entry.items == [.file(path: "files/a.txt", version: link.version)])
        #expect(entry.link?.id == link.id)
        #expect(references.findEntry(seq: seq + 1) == nil)
    }

    @Test("The stored file never holds the whole link")
    func noToken() throws {
        let link = try fixture.create()
        _ = record(.build(link))

        let stored = String(decoding: try VersionedFile.build(store.find()), as: UTF8.self)
        #expect(!stored.contains(link.token))
    }

    @Test("What was stored is read back the same")
    func roundTrip() throws {
        _ = record(.build(try fixture.create(isOnce: true), device: DeviceSet.Handle.find("kitchen-pad")))
        _ = record(ActivitySubject(link: .build(try fixture.createUpload())))
        for item in [ActivityItem.photo(id: "p", copyPath: "out/p.jpg"), .contact(id: "c"), .event(id: "e", startMs: 4), .reminder(id: "r")] {
            _ = record(ActivitySubject(item: item))
        }

        let data = try VersionedFile.build(store.find())
        #expect(try VersionedFile.parse(data, as: ActivityReferencesFile.self) == store.find())
    }

    @Test("A shared photo is found by its id in Photos")
    func sharedPhoto() throws {
        let link = try fixture.links.create(NewFileLink(
            connectionId: "c1", path: "photos/AB-1/L0/001", name: "IMG_1.HEIC",
            version: FileVersion(sizeBytes: 1, modifiedMs: nil), ttlMs: 1000, isOnce: false
        ))
        #expect(ActivityItem.build(link) == .photo(id: "AB-1/L0/001", copyPath: nil))
    }

    @Test("An upload link's entry shows the files that arrived through it")
    func uploads() throws {
        let upload = ActivityLink.build(try fixture.createUpload())
        let seq = record(ActivitySubject(link: upload))
        #expect(references.findEntry(seq: seq)?.items == [])

        let arrived = record(ActivitySubject(item: .file(path: "out/inbox/a.pdf", version: nil), link: upload))

        #expect(references.findEntry(seq: seq)?.items == [.file(path: "out/inbox/a.pdf", version: nil)])
        #expect(references.findEntry(seq: arrived)?.items == [.file(path: "out/inbox/a.pdf", version: nil)])
        #expect(store.find().links.count == 1)
    }

    @Test("A link's end is kept once, on every entry that names it")
    func ends() throws {
        let link = try fixture.create(isOnce: true)
        let shared = record(.build(link))
        let sent = record(.build(link))
        fixture.links.finish(link, isSent: true)
        let ending = try #require(fixture.endings.list().first)
        references.endLinks(ending)
        references.endLinks(FileLinkEnding(linkIds: [link.id], connectionId: "c1", end: FileLinkEnd(cause: .access, atMs: 9_999_999)))

        for seq in [shared, sent] {
            #expect(references.findEntry(seq: seq)?.link?.end == FileLinkEnd(cause: .used, atMs: 1_000_000))
        }
    }

    @Test("Ending one agent's links leaves another agent's alone")
    func otherAgent() throws {
        let link = try fixture.create()
        let seq = record(.build(link))
        references.endLinks(FileLinkEnding(linkIds: [link.id], connectionId: "c2", end: FileLinkEnd(cause: .agent, atMs: 1)))
        #expect(references.findEntry(seq: seq)?.link?.end == nil)
    }

    @Test("Disconnecting an agent forgets its items and links and no one else's")
    func forget() throws {
        let gone = record(.build(try fixture.create()))
        let kept = record(.build(try fixture.create(connectionId: "c2")), connectionId: "c2")
        references.forget(connectionId: "c1")
        #expect(references.findEntry(seq: gone) == nil)
        #expect(references.findEntry(seq: kept) != nil)
        #expect(store.find().links.map(\.connectionId) == ["c2"])
    }

    @Test("Only the newest references are kept, and a link goes with its last one")
    func limit() throws {
        let first = record(.build(try fixture.create()))
        for _ in 0..<ActivityReferencesFile.limit {
            _ = record(ActivitySubject(item: .contact(id: "c")))
        }
        #expect(references.findEntry(seq: first) == nil)
        #expect(store.find().references.count == ActivityReferencesFile.limit)
        #expect(store.find().links.isEmpty)
    }

    @Test("A reference that isn't saved is logged")
    func notSaved() {
        store.isFailing = true
        _ = record(ActivitySubject(item: .contact(id: "c")))
        #expect(log.list() == [ActivityReferences.notSavedEvent])
    }
}

@Suite("File link endings") struct FileLinkEndingTests {
    private let fixture = FileLinkFixture()

    @Test("Each way a link ends says why, and when")
    func causes() throws {
        let used = try fixture.create(isOnce: true)
        fixture.links.finish(used, isSent: true)
        let upload = try fixture.createUpload()
        #expect(fixture.links.claimUpload(upload))
        let revoked = try fixture.create()
        _ = try fixture.links.revoke(.id(prefix: revoked.id), connectionId: "c1", by: .owner)
        let left = [try fixture.create().id, try fixture.createUpload().id]
        fixture.links.endAll(connectionId: "c1")

        let endings = fixture.endings.list()
        #expect(endings.map(\.end.cause) == [.used, .used, .owner, .access])
        #expect(endings.map(\.linkIds) == [[used.id], [upload.id], [revoked.id], Set(left)])
        #expect(endings.allSatisfy { $0.end.atMs == 1_000_000 && $0.connectionId == "c1" })
    }

    @Test("A download that was cut off, or can be repeated, ends nothing")
    func stillWorking() throws {
        fixture.links.finish(try fixture.create(isOnce: true), isSent: false)
        fixture.links.finish(try fixture.create(), isSent: true)
        #expect(fixture.endings.list().isEmpty)
    }
}
