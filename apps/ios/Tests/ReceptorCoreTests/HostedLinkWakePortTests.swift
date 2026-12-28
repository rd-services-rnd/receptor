import Foundation
import Testing
@testable import ReceptorCore

private final class HeldRequestHandler: GatewayRequestHandler, @unchecked Sendable {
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

private final class NotifiedIds: @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [String] = []

    func add(_ id: String) {
        lock.withLock { entries.append(id) }
    }

    var items: [String] {
        lock.withLock { entries }
    }
}

@Suite("HostedLink wake port")
struct HostedLinkWakePortTests {
    private static let wakeOne = PushWakeSignal(wakeId: "wake-1", kind: .background)
    private static let requestJson = "{\"t\":\"req\",\"id\":\"0123456789abcdef0123456789abcdef\",\"method\":\"GET\",\"path\":\"/health\",\"headers\":{},\"body\":\"\"}"

    private struct Rig {
        let link: HostedLink
        let gateway: GatewayLink
        let port: HostedLinkWakePort
        let driver: PushWakeDriver
        let webSocket: FakeWebSocketPort
        let store: InMemoryEnrolmentStore
        let reports: ReportList
        let notified: NotifiedIds
    }

    private static let enrolment = HostedEnrolment(
        control: "relay.example.test",
        id: "0123456789ab",
        secret: String(repeating: "a", count: 64),
        host: "0123456789ab.example.test"
    )

    private func makeRig(session: FakeWebSocketSession, handler: any GatewayRequestHandler = NoOpRequestHandler()) -> Rig {
        let store = InMemoryEnrolmentStore(enrolment: Self.enrolment)
        let webSocket = FakeWebSocketPort { _, _ in session }
        let gateway = GatewayLink(handler: handler, reportUsageLimit: { _ in }, recordFailure: { _ in })
        let link = HostedLink(
            control: "https://relay.example.test/",
            pass: .none,
            store: store,
            gateway: gateway,
            http: FakeHttpPort(),
            webSocket: webSocket,
            sleeper: FakeSleeper(),
            clock: TestClock(),
            recordFailure: { _ in },
            reconnect: .onDemand
        )
        let notified = NotifiedIds()
        let port = HostedLinkWakePort(link: link, gateway: gateway, notifyOwner: { notified.add($0) })
        let reports = ReportList()
        let listener: @Sendable (PushWakeReport) async -> Void = { reports.add($0) }
        let driver = PushWakeDriver(
            machine: PushWakeMachine(),
            link: port,
            clock: ManualClock(nowMs: 1_000),
            sleeper: ManualSleeper(),
            recordFailure: { _ in },
            onReport: listener
        )
        return Rig(
            link: link,
            gateway: gateway,
            port: port,
            driver: driver,
            webSocket: webSocket,
            store: store,
            reports: reports,
            notified: notified
        )
    }

    private static func isAsleep(_ state: HostedLinkState) -> Bool {
        if case .asleep = state { return true }
        return false
    }

    private func feedStates(_ rig: Rig, from start: Int) async -> Int {
        let history = await rig.link.stateHistory
        for state in history.dropFirst(start) {
            await rig.driver.handle(linkState: state)
        }
        return history.count
    }

    @Test("A push starts the link, the link's states drive the machine, and closing stops the link")
    func pushStartsAndCloseStops() async {
        let session = FakeWebSocketSession()
        let rig = makeRig(session: session)

        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        await rig.link.waitForState(where: Self.isAsleep)
        let fed = await feedStates(rig, from: 0)
        #expect(await rig.driver.phase == .serving)
        #expect(await rig.webSocket.connects.count == 1)
        #expect(await rig.webSocket.connects.first?.headers["receptor-platform"] == "ios")

        await rig.driver.handle(.backgroundBudgetExpiring)
        #expect(await rig.link.state == .off)
        await session.waitForClose(count: 1)
        #expect(await rig.driver.phase == .closing)

        _ = await feedStates(rig, from: fed)
        #expect(await rig.driver.phase == .sleeping)
        #expect(rig.reports.items == [.wakeFinished(wakeId: "wake-1", outcome: .idle)])
    }

    @Test("Closing for the wake machine sends its close code and reason to the relay")
    func closeSendsCodeAndReason() async {
        let session = FakeWebSocketSession()
        let rig = makeRig(session: session)

        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        await rig.link.waitForState(where: Self.isAsleep)
        _ = await feedStates(rig, from: 0)
        await rig.driver.handle(.backgroundBudgetExpiring)
        await session.waitForClose(count: 1)

        let close = await session.closeCalls.first
        #expect(close?.code == PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose)
        #expect(close?.reason == PushWakeOpenWireNames.ProvisionalCloseReason.backgroundBudget)
    }

    @Test func aRequestHeaderWithoutItsBodyPreventsAnIdleClose() async {
        let session = FakeWebSocketSession()
        let rig = makeRig(session: session)
        await rig.port.connect(wakeId: nil)
        await rig.link.waitForState(where: Self.isAsleep)
        let request = GatewayInput.Request(
            id: String(repeating: "a", count: 32), method: "PUT", path: "/u/t/x",
            query: [:], headers: [:], body: .text("")
        )
        await rig.gateway.holdUntilBody(.init(head: request, bodyBytes: 3), send: session.send)
        #expect(await !rig.port.canCloseIdleConnection())
        await rig.gateway.cancel(id: request.id)
        #expect(await rig.port.canCloseIdleConnection())
        await rig.link.stop()
    }

    @Test("Cancelling active requests cancels the gateway's running requests")
    func cancelActiveRequestsCancelsGateway() async {
        let session = FakeWebSocketSession()
        let handler = HeldRequestHandler()
        let rig = makeRig(session: session, handler: handler)

        await rig.port.connect(wakeId: nil)
        await rig.link.waitForState(where: Self.isAsleep)
        await session.push(.frame(.text(Self.requestJson)))
        await handler.started.wait()
        #expect(await rig.gateway.activeRequestCount == 1)

        await rig.port.cancelActiveRequests()
        #expect(await rig.gateway.activeRequestCount == 0)
        while !handler.wasCancelled {
            await Task.yield()
        }
        #expect(await rig.link.state == .asleep(host: Self.enrolment.host, isLinked: true))
        await rig.port.close(code: 1000, reason: "idle", historyReason: .backgrounded)
    }

    @Test("Asking the owner passes the request id to the closure")
    func notifyOwnerCallsClosure() async {
        let rig = makeRig(session: FakeWebSocketSession())
        await rig.port.notifyOwnerForApproval(requestId: "r1")
        #expect(rig.notified.items == ["r1"])
    }

    @Test("A relay-deleted close retires the machine and reports the forgotten enrolment")
    func relayDeletedRetires() async {
        let session = FakeWebSocketSession()
        let rig = makeRig(session: session)

        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        await rig.link.waitForState(where: Self.isAsleep)
        let fed = await feedStates(rig, from: 0)

        await session.push(.closed(code: 4002, reason: "deleted"))
        await rig.link.waitForState { $0 == .givenUp }
        _ = await feedStates(rig, from: fed)

        #expect(await rig.driver.phase == .retired)
        #expect(rig.reports.items == [.enrolmentForgotten, .wakeFinished(wakeId: "wake-1", outcome: .retired)])
        #expect(await rig.store.findEnrolment() == nil)
    }
}
