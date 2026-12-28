import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct TemporaryFolder {
    let root: URL
    let folder: StorageFolder

    init() throws {
        root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        folder = try StorageFolder.create(in: root)
    }

    func delete() {
        do {
            try FileManager.default.removeItem(at: root)
        } catch {
            Issue.record(error)
        }
    }
}

final class MovingClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var nowValueMs: Int64

    init(startMs: Int64) {
        nowValueMs = startMs
    }

    func nowMs() -> Int64 {
        lock.withLock { nowValueMs }
    }

    func advance(ms: Int64) {
        lock.withLock { nowValueMs += ms }
    }
}

final class SteppingClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var nowValueMs: Int64

    init(startMs: Int64) {
        nowValueMs = startMs
    }

    func nowMs() -> Int64 {
        lock.withLock {
            nowValueMs += 1
            return nowValueMs
        }
    }
}
