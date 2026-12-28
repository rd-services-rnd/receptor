import Foundation
import Synchronization
import Testing
@testable import ConnectionDiagnostics
@testable import ReceptorCore

struct ConnectionFileTests {
    private let file = ConnectionFile(url: FileManager.default.temporaryDirectory.appending(path: UUID().uuidString))
    private let first = ConnectionEvent(atMs: 1, event: .processStarted(lastStop: .unknown))
    private let next = ConnectionEvent(atMs: 2, event: .socketOpened(clockSkewMs: nil))

    @Test func appendsToTheSameFile() throws {
        try file.append(first)
        defer { try? FileManager.default.removeItem(at: file.url) }
        #expect(try file.load() == [first])
        let reader = try FileHandle(forReadingFrom: file.url)
        defer { try? reader.close() }
        let prefix = try #require(try reader.readToEnd())
        try file.append(next)
        let appended = try #require(try reader.readToEnd())
        #expect(!appended.isEmpty)
        #expect(try Data(contentsOf: file.url) == prefix + appended)
        #expect(try file.load() == [first, next])
    }

    @Test func interruptedAppendLosesOnlyIncompleteLineAndCanResume() throws {
        try file.append(first)
        defer { try? FileManager.default.removeItem(at: file.url) }
        try file.append(next)
        let prefix = try Data(contentsOf: file.url)
        try file.append(first)
        let whole = try Data(contentsOf: file.url)
        for offset in prefix.count..<whole.count {
            try whole.prefix(offset).write(to: file.url)
            #expect(try file.load() == [first, next])
            #expect(try Data(contentsOf: file.url) == prefix)
        }
        try file.append(next)
        #expect(try file.load() == [first, next, next])
    }

    @Test func ordinaryEventsAppendImmediatelyAndTheCapDoesNotTriggerRepeatedRewrites() async {
        let now = SystemClock().nowMs()
        let row = ConnectionEvent(atMs: now, event: .socketOpened(clockSkewMs: nil))
        let saved = Mutex(Array(repeating: row, count: ConnectionHistory.limit - 1))
        let rewrites = Mutex(0)
        let journal = ConnectionJournal(clock: SystemClock(), load: { saved.withLock { $0 } }, append: { entry in
            saved.withLock { $0.append(entry) }
            return true
        }, save: { entries in
            rewrites.withLock { $0 += 1 }
            saved.withLock { $0 = entries }
            return true
        })
        await journal.append(row)
        #expect(saved.withLock { $0.count } == ConnectionHistory.limit)
        #expect(rewrites.withLock { $0 } == 0)
        for _ in 0..<50 { await journal.append(row) }
        let snapshot = await journal.snapshot()
        #expect(rewrites.withLock { $0 } == 1)
        #expect(saved.withLock { $0 } == snapshot)
        #expect(snapshot.count <= ConnectionHistory.limit)
    }
}
