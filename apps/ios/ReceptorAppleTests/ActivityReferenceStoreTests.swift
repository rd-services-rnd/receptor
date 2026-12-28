import Foundation
import Testing
@testable import Receptor
@testable import ReceptorCore

struct ActivityReferenceStoreTests {
    private func open(_ temporary: TemporaryFolder) -> ActivityReferences {
        ActivityReferences(store: FileActivityReferenceStore(folder: temporary.folder), recordFailure: { _ in })
    }

    private func record(_ detail: String) -> AuditEntry {
        AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: 1))
            .record(actor: "c1", action: OwnerAuditAction.filesUpload.key, detail: detail)
    }

    @Test func anEntrysItemAndLinkAreStillThereAfterARestart() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let link = UploadLink(token: "abcdefgh-secret", connectionId: "c1", folder: "out/inbox", maxBytes: 9, expiresAtMs: 9)
        let item = ActivityItem.file(path: "out/inbox/a.txt", version: FileVersion(sizeBytes: 5, modifiedMs: 1))
        let entry = record("a.txt")
        open(temporary).add(ActivitySubject(item: item, link: .build(link)), to: entry)

        let kept = try #require(open(temporary).findEntry(seq: entry.seq))

        #expect(kept.items == [item])
        #expect(kept.link == .build(link))
        let stored = try String(contentsOf: temporary.folder.fileUrl(.activityReferences), encoding: .utf8)
        #expect(!stored.contains(link.token))
    }

    @Test func aFileFromANewerBuildIsLeftAsItIs() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let newer = Data(#"{"version":99,"content":{"future":true}}"#.utf8)
        let url = temporary.folder.fileUrl(.activityReferences)
        try newer.write(to: url)
        let entry = record("a.txt")

        open(temporary).add(ActivitySubject(item: .contact(id: "A1")), to: entry)

        #expect(try Data(contentsOf: url) == newer)
    }
}
