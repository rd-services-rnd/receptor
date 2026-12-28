import Foundation
import Testing
import Synchronization
@testable import ReceptorCore

private actor FrameCollector {
    private var frames: [GatewayFrame] = []
    private var waiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []

    func append(_ frame: GatewayFrame) {
        frames.append(frame)
        var remaining: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
        for waiter in waiters {
            if frames.count >= waiter.count {
                waiter.continuation.resume()
            } else {
                remaining.append(waiter)
            }
        }
        waiters = remaining
    }

    func all() -> [GatewayFrame] {
        frames
    }

    func textObjects() throws -> [[String: JsonValue]] {
        try frames.compactMap { frame in
            guard case .text(let text) = frame else { return nil }
            return try JsonValue.parseData(Data(text.utf8)).objectValue
        }
    }

    func waitForCount(_ count: Int) async {
        if frames.count >= count {
            return
        }
        await withCheckedContinuation { continuation in
            waiters.append((count, continuation))
        }
    }
}

private final class FailureCollector: @unchecked Sendable {
    private let lock = NSLock()
    private var messages: [String] = []

    func record(_ message: String) {
        lock.withLock {
            messages.append(message)
        }
    }

    func all() -> [String] {
        lock.withLock {
            messages
        }
    }
}

private actor CountingBusyTracker: GatewayBusyTracker {
    private(set) var begins = 0
    private(set) var ends = 0
    private var endWaiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []

    func begin() async {
        begins += 1
    }

    func end() async {
        ends += 1
        var remaining: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []
        for waiter in endWaiters {
            if ends >= waiter.count {
                waiter.continuation.resume()
            } else {
                remaining.append(waiter)
            }
        }
        endWaiters = remaining
    }

    func waitForEnds(_ count: Int) async {
        if ends >= count {
            return
        }
        await withCheckedContinuation { continuation in
            endWaiters.append((count, continuation))
        }
    }
}

private actor AsyncGate {
    private var released = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    func wait() async {
        if released {
            return
        }
        await withCheckedContinuation { continuation in
            waiters.append(continuation)
        }
    }

    func open() {
        released = true
        let pending = waiters
        waiters.removeAll()
        for waiter in pending {
            waiter.resume()
        }
    }
}

private final class StubRequestHandler: GatewayRequestHandler, @unchecked Sendable {
    private let onHandle: @Sendable (GatewayInput.Request, EnrolledPhone, GatewayExchange) async throws -> Void

    init(_ onHandle: @escaping @Sendable (GatewayInput.Request, EnrolledPhone, GatewayExchange) async throws -> Void) {
        self.onHandle = onHandle
    }

    func handle(request: GatewayInput.Request, phone: EnrolledPhone, exchange: GatewayExchange) async throws {
        try await onHandle(request, phone, exchange)
    }
}

private enum LinkTestError: Error {
    case boom
    case sendFailed
}

@Suite("GatewayLink")
struct GatewayLinkTests {
    private let phone = EnrolledPhone.parse(id: "0123456789ab", recordFailure: { _ in })

    private func id(_ n: Int) -> String {
        let raw = String(n)
        return String(repeating: "0", count: 32 - raw.count) + raw
    }

    private func request(_ n: Int, path: String = "/health") -> GatewayInput.Request {
        GatewayInput.Request(id: id(n), method: "GET", path: path, query: [:], headers: [:], body: .text(""))
    }

    @Test(arguments: [true, false])
    func endPrecedesConfirmationAndIdleEvenWithoutAnAnswer(confirmed: Bool) async throws {
        let busy = CountingBusyTracker()
        let frames = FrameCollector()
        let checking = AsyncGate()
        let release = AsyncGate()
        let events = Mutex<[ConnectionEvent.Kind]>([])
        let failures = FailureCollector()
        let link = GatewayLink(
            handler: StubRequestHandler { _, _, exchange in try await exchange.respond(.empty(status: 204)) },
            recordConnection: { event in events.withLock { $0.append(event) } },
            busy: busy, reportUsageLimit: { _ in }, recordFailure: failures.record
        )
        await link.start(request(1), phone: phone, confirm: {
            await checking.open()
            await release.wait()
            return confirmed
        }, send: { await frames.append($0) })
        await checking.wait()
        #expect(await busy.ends == 0)
        #expect(await frames.all().last == .text(GatewayReply.buildEnd(id: id(1))))
        let key = try #require(ConnectionEvent.RequestId(id(1)))
        guard case .replyEnded(key, _, .ok) = events.withLock({ $0.dropLast().last }) else {
            Issue.record("Reply did not end before confirmation")
            await release.open()
            return
        }
        await release.open()
        await busy.waitForEnds(1)
        #expect(await busy.ends == 1)
        #expect(try await frames.textObjects().compactMap { $0["t"]?.stringValue } == ["head", "end"])
        #expect(failures.all().isEmpty)
        guard case .replyConfirmation(key, confirmed, let elapsed) = events.withLock({ $0.last }) else {
            Issue.record("Confirmation missing")
            return
        }
        #expect(elapsed >= 0)
    }

    @Test("Duplicate running id is rejected and silent cancellation records no failure")
    func duplicateRunningAndSilentCancel() async throws {
        let failures = FailureCollector()
        let busy = CountingBusyTracker()
        let collector = FrameCollector()
        let started = AsyncGate()
        let release = AsyncGate()
        let handlerCalls = FailureCollector()
        let link = GatewayLink(
            handler: StubRequestHandler { req, _, exchange in
                handlerCalls.record(req.path)
                await started.open()
                await release.wait()
                try Task.checkCancellation()
                try await exchange.respond(.text(status: 200, contentType: "text/plain", body: "once"))
            },
            busy: busy,
            reportUsageLimit: { _ in },
            recordFailure: { failures.record($0) }
        )
        let send: @Sendable (GatewayFrame) async throws -> Void = { await collector.append($0) }

        await link.start(request(1, path: "/first"), phone: phone, send: send)
        await started.wait()
        await link.start(request(1, path: "/second"), phone: phone, send: send)
        #expect(await link.activeRequestCount == 1)
        #expect(await busy.begins == 1)
        await release.open()
        await busy.waitForEnds(1)
        await collector.waitForCount(3)
        #expect(handlerCalls.all() == ["/first"])
        #expect(failures.all() == ["Gateway request id reused"])

        let cancelStarted = AsyncGate()
        let cancelForever = AsyncGate()
        let cancelLink = GatewayLink(
            handler: StubRequestHandler { _, _, _ in
                await cancelStarted.open()
                await withTaskCancellationHandler {
                    await cancelForever.wait()
                } onCancel: {
                    Task { await cancelForever.open() }
                }
                try Task.checkCancellation()
            },
            busy: busy,
            reportUsageLimit: { _ in },
            recordFailure: { failures.record($0) }
        )
        let cancelCollector = FrameCollector()
        await cancelLink.start(request(2), phone: phone) { await cancelCollector.append($0) }
        await cancelStarted.wait()
        await cancelLink.cancel(id: id(2))
        await busy.waitForEnds(2)
        #expect(await cancelLink.activeRequestCount == 0)
        #expect(await cancelCollector.all().isEmpty)
        #expect(failures.all() == ["Gateway request id reused"])
    }

    @Test("Unhandled error before and after head plus usageLimit callback")
    func unhandledErrorsAndUsageLimit() async throws {
        let failures = FailureCollector()
        let busy = CountingBusyTracker()
        let collector = FrameCollector()
        let limitGate = AsyncGate()
        let recordedLimits = FailureCollector()

        let link = GatewayLink(
            handler: StubRequestHandler { req, _, exchange in
                if req.path == "/after-head" {
                    try await exchange.respondEventStream { _ in
                        throw LinkTestError.boom
                    }
                }
                throw LinkTestError.boom
            },
            busy: busy,
            reportUsageLimit: { limit in
                recordedLimits.record("\(limit.limit.wireName):\(limit.used)")
                await limitGate.open()
            },
            recordFailure: { failures.record($0) }
        )

        await link.start(request(1, path: "/before-head"), phone: phone) { await collector.append($0) }
        await busy.waitForEnds(1)
        await collector.waitForCount(3)
        let beforeObjs = try await collector.textObjects()
        #expect(beforeObjs[0]["status"]?.intValue == 500)
        #expect(beforeObjs[1]["data"]?.stringValue == GatewayHttpReplyConstants.failedText)
        #expect(beforeObjs[2]["failed"] == nil)

        await link.start(request(2, path: "/after-head"), phone: phone) { await collector.append($0) }
        await busy.waitForEnds(2)
        await collector.waitForCount(5)
        let allObjs = try await collector.textObjects()
        #expect(allObjs[3]["status"]?.intValue == 200)
        #expect(allObjs[4]["t"]?.stringValue == "end")
        #expect(allObjs[4]["failed"]?.boolValue == true)

        let brokenLink = GatewayLink(
            handler: StubRequestHandler { _, _, _ in throw LinkTestError.boom },
            busy: busy,
            reportUsageLimit: { _ in throw LinkTestError.boom },
            recordFailure: { failures.record($0) }
        )
        await brokenLink.start(request(3), phone: phone) { _ in throw LinkTestError.sendFailed }
        await busy.waitForEnds(3)
        await link.startUsageLimitReport(GatewayUsageLimit(limit: .requestsPerDay, used: 2000, allowed: 2000, resetsInSeconds: 60))
        await limitGate.wait()
        #expect(recordedLimits.all() == ["requests-per-day:2000"])
        let failureList = failures.all()
        #expect(failureList.contains("Gateway request failed"))
        #expect(failureList.contains("Gateway failure reply failed"))
    }
}
