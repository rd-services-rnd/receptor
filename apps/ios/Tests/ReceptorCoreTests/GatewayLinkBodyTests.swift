import Foundation
import Testing
@testable import ReceptorCore

private actor BodyFrameCollector {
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

private final class BodyFailureCollector: @unchecked Sendable {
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

private final class BodyStubHandler: GatewayRequestHandler, @unchecked Sendable {
    private let onHandle: @Sendable (GatewayInput.Request, EnrolledPhone, GatewayExchange) async throws -> Void

    init(_ onHandle: @escaping @Sendable (GatewayInput.Request, EnrolledPhone, GatewayExchange) async throws -> Void) {
        self.onHandle = onHandle
    }

    func handle(request: GatewayInput.Request, phone: EnrolledPhone, exchange: GatewayExchange) async throws {
        try await onHandle(request, phone, exchange)
    }
}

@Suite("GatewayLink awaiting bodies")
struct GatewayLinkBodyTests {
    private let phone = EnrolledPhone.parse(id: "0123456789ab", recordFailure: { _ in })

    private func id(_ n: Int) -> String {
        let raw = String(n)
        return String(repeating: "0", count: 32 - raw.count) + raw
    }

    private func awaiting(_ n: Int, bodyBytes: Int = 3) -> GatewayInput.AwaitsBody {
        let head = GatewayInput.Request(id: id(n), method: "PUT", path: "/u/t/x", query: [:], headers: [:], body: .text(""))
        return GatewayInput.AwaitsBody(head: head, bodyBytes: bodyBytes)
    }

    private func assertRefusals(_ slice: ArraySlice<[String: JsonValue]>, ids: [String]) {
        let grouped = Dictionary(grouping: slice, by: { $0["id"]?.stringValue ?? "" })
        #expect(Set(grouped.keys) == Set(ids))
        for reqId in ids {
            let frames = grouped[reqId] ?? []
            #expect(frames.map { $0["t"]?.stringValue } == ["head", "chunk", "end"])
            #expect(frames.first?["status"]?.intValue == 503)
            #expect(frames.last?["failed"] == nil)
        }
    }

    @Test("Sixteen requests wait for body at once and seventeenth is refused 503")
    func awaitingBodyCap() async throws {
        let failures = BodyFailureCollector()
        let collector = BodyFrameCollector()
        let link = GatewayLink(
            handler: BodyStubHandler { _, _, exchange in try await exchange.respond(.empty(status: 200)) },
            reportUsageLimit: { _ in },
            recordFailure: { failures.record($0) }
        )
        let send: @Sendable (GatewayFrame) async throws -> Void = { await collector.append($0) }
        for n in 1...16 {
            await link.holdUntilBody(awaiting(n), send: send)
        }
        #expect(await link.awaitingBodyCount == 16)
        #expect(await collector.all().isEmpty)

        await link.holdUntilBody(awaiting(17), send: send)
        await collector.waitForCount(3)
        #expect(failures.all() == ["Gateway requests awaiting a body are full"])
        let objs = try await collector.textObjects()
        assertRefusals(objs[0..<3], ids: [id(17)])
    }

    @Test("Duplicate awaiting id, stray body, wrong length, valid body, and cancelAll")
    func bodyLifecycleAndRefusals() async throws {
        let failures = BodyFailureCollector()
        let collector = BodyFrameCollector()
        let receivedSizes = BodyFailureCollector()
        let link = GatewayLink(
            handler: BodyStubHandler { req, _, exchange in
                receivedSizes.record("\(req.body.sizeBytes)")
                try await exchange.respond(.empty(status: 204))
            },
            reportUsageLimit: { _ in },
            recordFailure: { failures.record($0) }
        )
        let send: @Sendable (GatewayFrame) async throws -> Void = { await collector.append($0) }

        await link.holdUntilBody(awaiting(1, bodyBytes: 3), send: send)
        await link.holdUntilBody(awaiting(1, bodyBytes: 9), send: send)
        await collector.waitForCount(3)
        #expect(await link.awaitingBodyCount == 0)
        await link.startWithBody(GatewayInput.Body(id: id(1), bytes: Data(count: 9)), phone: phone, send: send)
        await collector.waitForCount(6)

        await link.holdUntilBody(awaiting(2, bodyBytes: 3), send: send)
        await link.startWithBody(GatewayInput.Body(id: id(2), bytes: Data(count: 4)), phone: phone, send: send)
        await collector.waitForCount(9)

        await link.holdUntilBody(awaiting(3, bodyBytes: 3), send: send)
        await link.startWithBody(GatewayInput.Body(id: id(3), bytes: Data(count: 3)), phone: phone, send: send)
        await collector.waitForCount(11)

        await link.holdUntilBody(awaiting(4, bodyBytes: 3), send: send)
        await link.holdUntilBody(awaiting(5, bodyBytes: 3), send: send)
        await link.cancelAll()
        #expect(await link.awaitingBodyCount == 0)
        await link.startWithBody(GatewayInput.Body(id: id(4), bytes: Data(count: 3)), phone: phone, send: send)
        await link.startWithBody(GatewayInput.Body(id: id(5), bytes: Data(count: 3)), phone: phone, send: send)
        await collector.waitForCount(17)

        let objs = try await collector.textObjects()
        assertRefusals(objs[0..<3], ids: [id(1)])
        assertRefusals(objs[3..<6], ids: [id(1)])
        assertRefusals(objs[6..<9], ids: [id(2)])
        #expect(objs[9]["id"]?.stringValue == id(3))
        #expect(objs[9]["status"]?.intValue == 204)
        assertRefusals(objs[11..<17], ids: [id(4), id(5)])
        #expect(receivedSizes.all() == ["3"])
        #expect(failures.all() == [
            "Gateway request id reused",
            "Gateway body arrived for no request",
            "Gateway body didn't match its request",
            "Gateway body arrived for no request",
            "Gateway body arrived for no request",
        ])
    }
}
