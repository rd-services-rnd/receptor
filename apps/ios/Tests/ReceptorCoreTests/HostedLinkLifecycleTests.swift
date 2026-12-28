import Foundation
import Testing
@testable import ReceptorCore

private actor DelayedCancelSleeper: GatewaySleeper {
    private(set) var durations: [Int64] = []
    private var nextId: UInt64 = 0
    private var pending: [UInt64: CheckedContinuation<Void, any Error>] = [:]
    private var order: [UInt64] = []
    private var sleepWaiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
    private let firstCancelGate: TestGate

    init(firstCancelGate: TestGate) {
        self.firstCancelGate = firstCancelGate
    }

    func sleep(milliseconds: Int64) async throws {
        durations.append(milliseconds)
        let sleepIndex = durations.count
        var remaining: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
        for waiter in sleepWaiters {
            if durations.count >= waiter.count {
                waiter.continuation.resume()
            } else {
                remaining.append(waiter)
            }
        }
        sleepWaiters = remaining
        let id = nextId
        nextId &+= 1
        do {
            try await withTaskCancellationHandler {
                try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, any Error>) in
                    if Task.isCancelled {
                        continuation.resume(throwing: CancellationError())
                        return
                    }
                    order.append(id)
                    pending[id] = continuation
                }
            } onCancel: {
                Task { await self.cancel(id: id) }
            }
        } catch is CancellationError {
            if sleepIndex == 1 {
                await firstCancelGate.wait()
            }
            throw CancellationError()
        }
    }

    func waitForSleeps(_ count: Int) async {
        if durations.count >= count { return }
        await withCheckedContinuation { sleepWaiters.append((count, $0)) }
    }

    func wakeNext() {
        while !order.isEmpty {
            let id = order.removeFirst()
            if let cont = pending.removeValue(forKey: id) {
                cont.resume()
                return
            }
        }
    }

    private func cancel(id: UInt64) {
        if let cont = pending.removeValue(forKey: id) {
            cont.resume(throwing: CancellationError())
        }
    }
}

private actor SlowCancelSession: GatewayWebSocketSession {
    private let closeGate: TestGate

    init(closeGate: TestGate) {
        self.closeGate = closeGate
    }

    func confirmFrames() async -> Bool { true }

    func send(_ frame: GatewayFrame) async throws {}

    func receive() async throws -> GatewayWebSocketEvent? {
        await closeGate.wait()
        throw CancellationError()
    }

    func close(code: Int, reason: String) async {}
}

private final class BlockingRequestHandler: GatewayRequestHandler, @unchecked Sendable {
    let started = TestGate()
    let release = TestGate()
    private let lock = NSLock()
    private var cancelled = false

    var wasCancelled: Bool {
        lock.withLock { cancelled }
    }

    func handle(request: GatewayInput.Request, phone: EnrolledPhone, exchange: GatewayExchange) async throws {
        await started.open()
        await release.wait()
        if Task.isCancelled {
            lock.withLock { cancelled = true }
            throw CancellationError()
        }
        try await exchange.respond(.empty(status: 204))
    }
}

@Suite("HostedLink lifecycle races")
struct HostedLinkLifecycleTests {
    private func makeEnrolment() -> HostedEnrolment {
        HostedEnrolment(
            control: "relay.example.test",
            id: "0123456789ab",
            secret: String(repeating: "a", count: 64),
            host: "0123456789ab.example.test"
        )
    }

    @Test("Stale cancelled backoff sleep never cancels a later sleep")
    func staleSleepCancelDoesNotWakeNewSleep() async {
        let enrolment = makeEnrolment()
        let store = InMemoryEnrolmentStore(enrolment: enrolment)
        let firstCancelGate = TestGate()
        let sleeper = DelayedCancelSleeper(firstCancelGate: firstCancelGate)
        let session = FakeWebSocketSession()
        let ws = FakeWebSocketPort { attempt, _ in
            if attempt <= 3 {
                throw GatewayWebSocketError.dnsFailure
            }
            return session
        }
        let gateway = GatewayLink(handler: NoOpRequestHandler(), reportUsageLimit: { _ in }, recordFailure: { _ in })
        let link = HostedLink(
            control: "https://relay.example.test/",
            pass: .none,
            store: store,
            gateway: gateway,
            http: FakeHttpPort(),
            webSocket: ws,
            sleeper: sleeper,
            clock: TestClock(),
            recordFailure: { _ in },
            initialBackoffMs: 1_000,
            maxBackoffMs: 10_000
        )
        await link.start()

        await sleeper.waitForSleeps(1)
        await link.sendNetworkSignal(.retry)
        await sleeper.waitForSleeps(2)
        await firstCancelGate.open()
        await Task.yield()
        #expect(await ws.connects.count == 2)
        #expect(await sleeper.durations == [1_000, 1_000])

        await sleeper.wakeNext()
        await sleeper.waitForSleeps(3)
        #expect(await sleeper.durations == [1_000, 1_000, 2_000])
        await sleeper.wakeNext()
        await link.waitForState { if case .asleep = $0 { return true }; return false }
        await link.stop()
    }

    @Test("Stop and immediate restart isolates old generation session cleanup")
    func stopAndRestartIsolatesOldGenerationCleanup() async {
        let enrolment = makeEnrolment()
        let store = InMemoryEnrolmentStore(enrolment: enrolment)
        let oldCloseGate = TestGate()
        let session1 = SlowCancelSession(closeGate: oldCloseGate)
        let session2 = FakeWebSocketSession()
        let ws = FakeWebSocketPort { attempt, _ in
            let first: any GatewayWebSocketSession = session1
            let second: any GatewayWebSocketSession = session2
            return attempt == 1 ? first : second
        }
        let handler = BlockingRequestHandler()
        let gateway = GatewayLink(handler: handler, reportUsageLimit: { _ in }, recordFailure: { _ in })
        let link = HostedLink(
            control: "https://relay.example.test/",
            pass: .none,
            store: store,
            gateway: gateway,
            http: FakeHttpPort(),
            webSocket: ws,
            sleeper: FakeSleeper(),
            clock: TestClock(),
            recordFailure: { _ in }
        )

        await link.start()
        await link.waitForState { if case .asleep = $0 { return true }; return false }
        await link.stop()
        await link.start()
        await link.waitForState { if case .asleep = $0 { return true }; return false }

        let reqJson = "{\"t\":\"req\",\"id\":\"0123456789abcdef0123456789abcdef\",\"method\":\"GET\",\"path\":\"/health\",\"headers\":{},\"body\":\"\"}"
        await session2.push(.frame(.text(reqJson)))
        await handler.started.wait()
        #expect(await gateway.activeRequestCount == 1)

        await oldCloseGate.open()
        await Task.yield()
        #expect(await gateway.activeRequestCount == 1)
        #expect(await link.state == HostedLinkState.asleep(host: enrolment.host, isLinked: true))

        await handler.release.open()
        while await gateway.activeRequestCount > 0 {
            await Task.yield()
        }
        #expect(!handler.wasCancelled)
        await link.stop()
    }
}
