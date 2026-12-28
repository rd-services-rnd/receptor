import Foundation
import Testing
@testable import ReceptorCore

struct StubHttpRequest: Equatable, Sendable {
    let method: String
    let url: String
    let headers: [String: String]
    let body: String?
}

struct StubWsConnectCall: Equatable, Sendable {
    let url: String
    let headers: [String: String]
    let pingIntervalMs: Int64
}

actor FakeHttpPort: GatewayHttpPort {
    private var handler: @Sendable (Int, StubHttpRequest) async throws -> GatewayHttpResponse
    private(set) var requests: [StubHttpRequest] = []
    private var waiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []

    init(handler: @escaping @Sendable (Int, StubHttpRequest) async throws -> GatewayHttpResponse = { _, _ in
        GatewayHttpResponse(status: 500, body: "")
    }) {
        self.handler = handler
    }

    func send(method: String, url: String, headers: [(String, String)], body: String?) async throws -> GatewayHttpResponse {
        var headerMap: [String: String] = [:]
        for (name, value) in headers {
            headerMap[name.lowercased()] = value
        }
        let req = StubHttpRequest(method: method, url: url, headers: headerMap, body: body)
        requests.append(req)
        let attempt = requests.count
        var remaining: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
        for waiter in waiters {
            if requests.count >= waiter.count {
                waiter.continuation.resume()
            } else {
                remaining.append(waiter)
            }
        }
        waiters = remaining
        return try await handler(attempt, req)
    }

    func waitForRequests(_ count: Int) async {
        if requests.count >= count {
            return
        }
        await withCheckedContinuation { continuation in
            waiters.append((count, continuation))
        }
    }
}

actor FakeWebSocketSession: GatewayWebSocketSession {
    private var incoming: [GatewayWebSocketEvent] = []
    private var receiveWaiter: CheckedContinuation<GatewayWebSocketEvent?, any Error>?
    private var closedResult: GatewayWebSocketEvent?
    private(set) var sentFrames: [GatewayFrame] = []
    private(set) var closeCalls: [(code: Int, reason: String)] = []
    private var closeWaiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
    private var closed = false

    func push(_ event: GatewayWebSocketEvent) {
        if closed {
            return
        }
        if let waiter = receiveWaiter {
            receiveWaiter = nil
            waiter.resume(returning: event)
        } else {
            incoming.append(event)
        }
    }

    func confirmFrames() async -> Bool { true }

    func send(_ frame: GatewayFrame) async throws {
        sentFrames.append(frame)
    }

    func receive() async throws -> GatewayWebSocketEvent? {
        if !incoming.isEmpty {
            return incoming.removeFirst()
        }
        if let closedResult {
            return closedResult
        }
        if closed {
            return nil
        }
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                if !incoming.isEmpty {
                    continuation.resume(returning: incoming.removeFirst())
                    return
                }
                if let closedResult {
                    continuation.resume(returning: closedResult)
                    return
                }
                if closed {
                    continuation.resume(returning: nil)
                    return
                }
                if Task.isCancelled {
                    continuation.resume(throwing: CancellationError())
                    return
                }
                receiveWaiter = continuation
            }
        } onCancel: {
            Task {
                await self.cancelReceive()
            }
        }
    }

    func close(code: Int, reason: String) async {
        closeCalls.append((code, reason))
        var remaining: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
        for waiter in closeWaiters {
            if closeCalls.count >= waiter.count {
                waiter.continuation.resume()
            } else {
                remaining.append(waiter)
            }
        }
        closeWaiters = remaining
        closed = true
        let event = GatewayWebSocketEvent.closed(code: code, reason: reason)
        if let waiter = receiveWaiter {
            receiveWaiter = nil
            waiter.resume(returning: event)
        } else {
            closedResult = event
        }
    }

    func waitForClose(count: Int) async {
        if closeCalls.count >= count {
            return
        }
        await withCheckedContinuation { continuation in
            closeWaiters.append((count, continuation))
        }
    }

    private func cancelReceive() {
        if let waiter = receiveWaiter {
            receiveWaiter = nil
            waiter.resume(throwing: CancellationError())
        }
    }
}

actor FakeWebSocketPort: GatewayWebSocketPort {
    private var connector: @Sendable (Int, StubWsConnectCall) async throws -> any GatewayWebSocketSession
    private(set) var connects: [StubWsConnectCall] = []
    private var waiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []

    init(connector: @escaping @Sendable (Int, StubWsConnectCall) async throws -> any GatewayWebSocketSession) {
        self.connector = connector
    }

    func connect(url: String, headers: [(String, String)], pingIntervalMs: Int64) async throws -> any GatewayWebSocketSession {
        var headerMap: [String: String] = [:]
        for (name, value) in headers {
            headerMap[name.lowercased()] = value
        }
        let call = StubWsConnectCall(url: url, headers: headerMap, pingIntervalMs: pingIntervalMs)
        connects.append(call)
        let attempt = connects.count
        var remaining: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
        for waiter in waiters {
            if connects.count >= waiter.count {
                waiter.continuation.resume()
            } else {
                remaining.append(waiter)
            }
        }
        waiters = remaining
        return try await connector(attempt, call)
    }

    func waitForConnects(_ count: Int) async {
        if connects.count >= count {
            return
        }
        await withCheckedContinuation { continuation in
            waiters.append((count, continuation))
        }
    }
}

actor FakeSleeper: GatewaySleeper {
    private(set) var sleepDurations: [Int64] = []
    private var nextId: UInt64 = 0
    private var pendingOrder: [UInt64] = []
    private var pending: [UInt64: CheckedContinuation<Void, any Error>] = [:]
    private var sleepWaiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []

    func sleep(milliseconds: Int64) async throws {
        sleepDurations.append(milliseconds)
        var remaining: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
        for waiter in sleepWaiters {
            if sleepDurations.count >= waiter.count {
                waiter.continuation.resume()
            } else {
                remaining.append(waiter)
            }
        }
        sleepWaiters = remaining
        let id = nextId
        nextId &+= 1
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, any Error>) in
                if Task.isCancelled {
                    continuation.resume(throwing: CancellationError())
                    return
                }
                pendingOrder.append(id)
                pending[id] = continuation
            }
        } onCancel: {
            Task {
                await self.cancelPending(id: id)
            }
        }
    }

    func waitForSleeps(_ count: Int) async {
        if sleepDurations.count >= count {
            return
        }
        await withCheckedContinuation { continuation in
            sleepWaiters.append((count, continuation))
        }
    }

    func wakeNext() {
        while !pendingOrder.isEmpty {
            let id = pendingOrder.removeFirst()
            if let cont = pending.removeValue(forKey: id) {
                cont.resume()
                return
            }
        }
    }

    private func cancelPending(id: UInt64) {
        if let cont = pending.removeValue(forKey: id) {
            cont.resume(throwing: CancellationError())
        }
    }
}

final class TestClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var value: Int64

    init(nowMs: Int64 = 50_000) {
        self.value = nowMs
    }

    func nowMs() -> Int64 {
        lock.withLock { value }
    }
}

actor TestGate {
    private var opened = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    func wait() async {
        if opened {
            return
        }
        await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                if opened || Task.isCancelled {
                    continuation.resume()
                    return
                }
                waiters.append(continuation)
            }
        } onCancel: {
            Task { await self.open() }
        }
    }

    func open() {
        opened = true
        let list = waiters
        waiters.removeAll()
        for waiter in list {
            waiter.resume()
        }
    }
}

final class TestFailureList: @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [String] = []

    func add(_ message: String) {
        lock.withLock {
            entries.append(message)
        }
    }

    var items: [String] {
        lock.withLock {
            entries
        }
    }
}

final class NoOpRequestHandler: GatewayRequestHandler, @unchecked Sendable {
    func handle(request: GatewayInput.Request, phone: EnrolledPhone, exchange: GatewayExchange) async throws {}
}
