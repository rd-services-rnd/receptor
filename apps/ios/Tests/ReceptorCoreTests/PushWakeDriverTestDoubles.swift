import Foundation
import Testing
@testable import ReceptorCore

enum WakePortCall: Equatable, Sendable {
    case connect(wakeId: String?)
    case close(code: Int, reason: String)
    case cancelActiveRequests
    case notifyOwner(requestId: String)
}

actor RecordingWakePort: PushWakeLinkPort {
    private(set) var calls: [WakePortCall] = []
    private var waiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
    private var cancelGate: TestGate?
    let checking = TestGate()
    private var pong: TestGate?

    func holdIdleCheck(until gate: TestGate) {
        pong = gate
    }

    private var receivingBody = false

    func setReceivingBody(_ value: Bool) {
        receivingBody = value
    }

    func canCloseIdleConnection() async -> Bool {
        let idle = !receivingBody
        await checking.open()
        await pong?.wait()
        return idle
    }

    func holdCancelActiveRequests(until gate: TestGate) {
        cancelGate = gate
    }

    func connect(wakeId: String?) async {
        record(.connect(wakeId: wakeId))
    }

    func close(code: Int, reason: String, historyReason: ConnectionEvent.Reason) async {
        record(.close(code: code, reason: reason))
    }

    func cancelActiveRequests() async {
        record(.cancelActiveRequests)
        await cancelGate?.wait()
    }

    func notifyOwnerForApproval(requestId: String) async {
        record(.notifyOwner(requestId: requestId))
    }

    func waitForCalls(_ count: Int) async {
        if calls.count >= count {
            return
        }
        await withCheckedContinuation { continuation in
            waiters.append((count, continuation))
        }
    }

    private func record(_ call: WakePortCall) {
        calls.append(call)
        let ready = waiters.filter { calls.count >= $0.count }
        waiters.removeAll { calls.count >= $0.count }
        for waiter in ready {
            waiter.continuation.resume()
        }
    }
}

final class ManualClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var value: Int64

    init(nowMs: Int64) {
        self.value = nowMs
    }

    func nowMs() -> Int64 {
        lock.withLock { value }
    }

    func set(_ nowMs: Int64) {
        lock.withLock { value = nowMs }
    }
}

actor ManualSleeper: GatewaySleeper {
    private let ignoresCancellation: Bool
    private(set) var durations: [Int64] = []
    private(set) var cancelledIndices: Set<Int> = []
    private var pending: [Int: CheckedContinuation<Void, any Error>] = [:]
    private var waiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []

    init(ignoresCancellation: Bool = false) {
        self.ignoresCancellation = ignoresCancellation
    }

    func sleep(milliseconds: Int64) async throws {
        let index = durations.count
        durations.append(milliseconds)
        let ready = waiters.filter { durations.count >= $0.count }
        waiters.removeAll { durations.count >= $0.count }
        for waiter in ready {
            waiter.continuation.resume()
        }
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, any Error>) in
                pending[index] = continuation
            }
        } onCancel: {
            Task { await self.cancel(index: index) }
        }
    }

    func waitForSleeps(_ count: Int) async {
        if durations.count >= count {
            return
        }
        await withCheckedContinuation { continuation in
            waiters.append((count, continuation))
        }
    }

    func wake(_ index: Int) {
        pending.removeValue(forKey: index)?.resume()
    }

    func wakeAll() {
        let all = pending
        pending.removeAll()
        for continuation in all.values {
            continuation.resume()
        }
    }

    func waitForCancel(of index: Int) async {
        while !cancelledIndices.contains(index) {
            await Task.yield()
        }
    }

    private func cancel(index: Int) {
        cancelledIndices.insert(index)
        if ignoresCancellation {
            return
        }
        pending.removeValue(forKey: index)?.resume(throwing: CancellationError())
    }
}

final class ReportList: @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [PushWakeReport] = []

    func add(_ report: PushWakeReport) {
        lock.withLock { entries.append(report) }
    }

    var items: [PushWakeReport] {
        lock.withLock { entries }
    }
}

func settleDriverTasks() async {
    for _ in 0..<200 {
        await Task.yield()
    }
}
