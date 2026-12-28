import Foundation
import Testing
@testable import ReceptorCore

private struct AuditVectorFile: Decodable {
    let genesis: String
    let maxDetail: Int
    let entries: [AuditVectorEntry]
}

private struct AuditVectorEntry: Decodable {
    let seq: Int64
    let ts: Int64
    let actor: String
    let action: String
    let rawDetail: String
    let detail: String
    let outcome: String
    let prev: String
    let hash: String
}

private final class SequenceClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var timestamps: [Int64]
    private var index = 0

    init(_ timestamps: [Int64]) {
        self.timestamps = timestamps
    }

    func nowMs() -> Int64 {
        lock.withLock {
            let value = timestamps[index]
            if index + 1 < timestamps.count {
                index += 1
            }
            return value
        }
    }
}

@Suite struct AuditLogTests {
    @Test func goldenVectorsMatchJvmKotlinxSerializationHashes() throws {
        let fixture = try VectorFiles.decode(AuditVectorFile.self, from: "audit-chain.json")
        #expect(AuditEntry.genesis == fixture.genesis)
        #expect(AuditEntry.maxDetail == fixture.maxDetail)

        let store = InMemoryAuditStore()
        let clock = SequenceClock(fixture.entries.map(\.ts))
        let log = AuditLog(store: store, clock: clock)
        #expect(log.isFromGenesis())

        for expected in fixture.entries {
            #expect(AuditEntry.clipDetail(expected.rawDetail) == expected.detail)
            let recorded = log.record(
                actor: expected.actor,
                action: expected.action,
                detail: expected.rawDetail,
                outcome: expected.outcome
            )
            #expect(recorded.seq == expected.seq)
            #expect(recorded.ts == expected.ts)
            #expect(recorded.detail == expected.detail)
            #expect(recorded.prev == expected.prev)
            #expect(recorded.hash == expected.hash)
        }

        let verification = log.verify()
        #expect(verification.isOk)
        #expect(verification.entries == Int64(fixture.entries.count))
        #expect(verification.firstBadSeq == nil)
        #expect(log.isFromGenesis())
    }

    @Test func chainVerifiesAndDetectsTampering() {
        let store = InMemoryAuditStore()
        let log = AuditLog(store: store, clock: SequenceClock([42]))
        log.record(actor: "system", action: "broker.start", detail: "")
        log.record(actor: "c1", action: "cmd", detail: "receptor status")
        log.record(actor: "owner", action: "confirm", detail: "client Claude", outcome: "approved")

        #expect(log.verify().isOk)
        #expect(log.verify().entries == 3)
        #expect(log.recent(limit: 1).first?.action == "confirm")
        #expect(log.recent(limit: 10, actor: "c1").count == 1)
        #expect(log.recent(limit: 0).isEmpty)

        let original = store.listAll()[1]
        store.replaceEntry(
            at: 1,
            with: AuditEntry(
                seq: original.seq,
                ts: original.ts,
                actor: original.actor,
                action: original.action,
                detail: "receptor nothing",
                outcome: original.outcome,
                prev: original.prev,
                hash: original.hash
            )
        )
        let tampered = log.verify()
        #expect(!tampered.isOk)
        #expect(tampered.firstBadSeq == 2)
    }

    @Test func deletionIsDetectedAndGenesisFlagUpdates() {
        let store = InMemoryAuditStore()
        let log = AuditLog(store: store, clock: SequenceClock([1]))
        #expect(log.isFromGenesis())

        for i in 0..<3 {
            log.record(actor: "system", action: "trigger.fire", detail: "e\(i)")
        }
        store.removeEntry(at: 1)
        let afterMiddleDelete = log.verify()
        #expect(!afterMiddleDelete.isOk)
        #expect(afterMiddleDelete.firstBadSeq == 3)
        #expect(log.isFromGenesis())

        store.removeEntry(at: 0)
        #expect(!log.isFromGenesis())
    }

    @Test func concurrentAppendsMaintainValidChain() async {
        let store = InMemoryAuditStore()
        let log = AuditLog(store: store, clock: SystemClock())
        await withTaskGroup(of: Void.self) { group in
            for i in 0..<40 {
                group.addTask {
                    log.record(actor: "worker-\(i % 4)", action: "cmd", detail: "item \(i)")
                }
            }
        }
        let verification = log.verify()
        #expect(verification.isOk)
        #expect(verification.entries == 40)
    }
}
