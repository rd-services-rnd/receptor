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

    private func makeLink(webSocket: FakeWebSocketPort, sleeper: FakeSleeper) -> HostedLink {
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
            reconnect: .onDemand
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
