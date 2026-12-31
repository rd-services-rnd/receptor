import Foundation
import Testing
@testable import ReceptorCore

@Suite("HostedLink on demand")
struct HostedLinkOnDemandTests {
    private func makeEnrolment() -> HostedEnrolment {
        HostedEnrolment(
            control: "relay.example.test",
            id: "0123456789ab",
            secret: String(repeating: "a", count: 64),
            host: "0123456789ab.example.test"
        )
    }

    private func makeLink(
        webSocket: FakeWebSocketPort,
        sleeper: FakeSleeper,
        onReadyReport: (@Sendable (ReadyReport) -> Void)? = nil
    ) -> HostedLink {
        HostedLink(
            control: "https://relay.example.test/",
            pass: .none,
            store: InMemoryEnrolmentStore(enrolment: makeEnrolment()),
            gateway: GatewayLink(handler: NoOpRequestHandler(), reportUsageLimit: { _ in }, recordFailure: { _ in }),
            http: FakeHttpPort(),
            webSocket: webSocket,
            sleeper: sleeper,
            clock: TestClock(),
            recordFailure: { _ in },
            reconnect: .onDemand,
            onReadyReport: onReadyReport
        )
    }

    private static func isFailed(_ state: HostedLinkState) -> Bool {
        if case .failed = state { return true }
        return false
    }

    private static func isAsleep(_ state: HostedLinkState) -> Bool {
        if case .asleep = state { return true }
        return false
    }

    @Test("A failed connect ends the loop without a backoff, and start tries again")
    func failedConnectWaitsForStart() async {
        let session = FakeWebSocketSession()
        let ws = FakeWebSocketPort { attempt, _ in
            if attempt == 1 {
                throw GatewayWebSocketError.dnsFailure
            }
            return session
        }
        let sleeper = FakeSleeper()
        let link = makeLink(webSocket: ws, sleeper: sleeper)

        await link.start()
        await link.waitForState(where: Self.isFailed)
        await link.start()
        await link.waitForState(where: Self.isAsleep)

        #expect(await ws.connects.count == 2)
        #expect(await sleeper.sleepDurations.isEmpty)
        #expect(await link.stateHistory == [
            .connecting,
            .failed(message: HostedFailureText.describe(GatewayWebSocketError.dnsFailure)),
            .connecting,
            .asleep(host: makeEnrolment().host, isLinked: true),
        ])
        await link.stop()
    }

    @Test("A connection the relay says is ready reaches the owner, and a broken one doesn't")
    func readyConnectionIsPassedOn() async throws {
        let ref = try ConnectionRef.parse(String(repeating: "a", count: 32))
        let session = FakeWebSocketSession()
        let (reports, sink) = AsyncStream.makeStream(of: ReadyReport.self)
        let link = makeLink(webSocket: FakeWebSocketPort { _, _ in session }, sleeper: FakeSleeper()) { sink.yield($0) }
        await link.start()
        await session.push(.frame(.text(#"{"t":"connection_ready"}"#)))
        await session.push(.frame(.text(#"{"t":"connection_ready","ref":"\#(ref.value)"}"#)))

        #expect(await reports.first { _ in true } == .ready(ref))
        await link.stop()
    }

    @Test("Only a relay that doesn't report ready connections is passed on as such")
    func aRelayWithoutReadyReportsIsPassedOn() async throws {
        let ref = try ConnectionRef.parse(String(repeating: "a", count: 32))
        let prefix = "0123456789ab.\(String(repeating: "c", count: 32))."
        for (field, expected) in [(#","connectionReady":true"#, ReadyReport.ready(ref)), ("", .unsupported)] {
            let session = FakeWebSocketSession()
            let (reports, sink) = AsyncStream.makeStream(of: ReadyReport.self)
            let link = makeLink(webSocket: FakeWebSocketPort { _, _ in session }, sleeper: FakeSleeper()) { sink.yield($0) }
            await link.start()
            await session.push(.frame(.text(#"{"t":"route","prefix":"\#(prefix)"\#(field)}"#)))
            await session.push(.frame(.text(#"{"t":"connection_ready","ref":"\#(ref.value)"}"#)))

            #expect(await reports.first { _ in true } == expected)
            await link.stop()
        }
    }

    @Test("A socket the relay closes stays closed until start")
    func closedSessionWaitsForStart() async {
        let first = FakeWebSocketSession()
        let second = FakeWebSocketSession()
        let ws = FakeWebSocketPort { attempt, _ in
            attempt == 1 ? first : second
        }
        let sleeper = FakeSleeper()
        let link = makeLink(webSocket: ws, sleeper: sleeper)

        await link.start()
        await link.waitForState(where: Self.isAsleep)
        await first.push(.closed(code: 1001, reason: "going away"))
        await link.waitForState(where: Self.isFailed)
        #expect(await link.state == .failed(message: HostedLink.closedByServersText))
        #expect(await ws.connects.count == 1)

        await link.start()
        await link.waitForState(where: Self.isAsleep)
        #expect(await ws.connects.count == 2)
        #expect(await sleeper.sleepDurations.isEmpty)
        await link.stop()
        #expect(await link.state == .off)
    }
}
