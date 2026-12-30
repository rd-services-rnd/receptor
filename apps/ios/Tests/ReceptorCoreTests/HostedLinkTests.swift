import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private enum SampleUnknownError: Error {
    case internalLeak
}

@Suite("HostedLink")
struct HostedLinkTests {
    private let relay = "https://relay.example.test/"
    private let normalizedRelay = "relay.example.test"
    private let prefix = "0123456789ab.\(String(repeating: "c", count: 32))."

    private func makeEnrolment(control: String = "relay.example.test") -> HostedEnrolment {
        HostedEnrolment(
            control: control,
            id: "0123456789ab",
            secret: String(repeating: "a", count: 64),
            host: "0123456789ab.example.test"
        )
    }

    private static func makeGrantedPass() -> HostedEnrolPass {
        let grant = GatewayGrant.find("user_1.\(String(repeating: "b", count: 64))")!
        return .signIn(GatewaySignIn.Granted(grant: grant, verifier: String(repeating: "v", count: 43)))
    }

    private func makeLink(
        control: String = "https://relay.example.test/",
        pass: HostedEnrolPass = HostedLinkTests.makeGrantedPass(),
        store: any GatewayEnrolmentStore,
        http: any GatewayHttpPort = FakeHttpPort(),
        webSocket: any GatewayWebSocketPort,
        sleeper: any GatewaySleeper = FakeSleeper(),
        clock: any Clock = TestClock(),
        failures: TestFailureList = TestFailureList(),
        initialBackoffMs: Int64 = 2_000,
        maxBackoffMs: Int64 = 10_000,
        socketHeaders: PhoneSocketHeaders = PhoneSocketHeaders(appVersion: nil, deviceName: nil),
        onStateChange: (@Sendable (HostedLinkState, LinkedAccount.Change) -> Void)? = nil
    ) -> HostedLink {
        let gateway = GatewayLink(
            handler: NoOpRequestHandler(),
            reportUsageLimit: { _ in },
            recordFailure: { failures.add($0) }
        )
        return HostedLink(
            control: control,
            pass: pass,
            store: store,
            gateway: gateway,
            http: http,
            webSocket: webSocket,
            sleeper: sleeper,
            clock: clock,
            recordFailure: { failures.add($0) },
            initialBackoffMs: initialBackoffMs,
            maxBackoffMs: maxBackoffMs,
            socketHeaders: socketHeaders,
            onStateChange: onStateChange
        )
    }

    @Test("HostedFailureText and HostedLinkState heartbeat mapping match contract")
    func failureTextAndHeartbeatStates() {
        #expect(HostedFailureText.describe(GatewayWebSocketError.dnsFailure) == "Can't find Receptor's servers on this network")
        #expect(HostedFailureText.describe(GatewayWebSocketError.tlsFailure) == "Couldn't make a secure connection to Receptor's servers")
        #expect(HostedFailureText.describe(GatewayWebSocketError.timeout) == "Receptor's servers didn't answer in time")
        #expect(HostedFailureText.describe(GatewayWebSocketError.unreachable) == "Can't reach Receptor's servers on this network")
        #expect(HostedFailureText.describe(GatewayWebSocketError.unauthorizedHandshake) == "Can't reach Receptor's servers on this network")
        #expect(HostedFailureText.describe(HostedEnrolmentError.failed(ownerText: "Custom owner text")) == "Custom owner text")
        #expect(HostedFailureText.describe(HostedEnrolmentError.signInRefused) == HostedEnrolmentReply.signInAgainText)
        #expect(HostedFailureText.describe(SampleUnknownError.internalLeak) == HostedFailureText.unreachable)

        #expect(HostedLinkState.off.toHeartbeatState() == HostedHeartbeatState.off)
        #expect(HostedLinkState.connecting.toHeartbeatState() == HostedHeartbeatState.connecting)
        #expect(HostedLinkState.asleep(host: "h", isLinked: true).toHeartbeatState() == HostedHeartbeatState.asleep)
        #expect(HostedLinkState.asleep(host: "h", isLinked: false).toHeartbeatState() == HostedHeartbeatState.notLinked)
        #expect(HostedLinkState.failed(message: "err").toHeartbeatState() == HostedHeartbeatState.failed)
        #expect(HostedLinkState.givenUp.toHeartbeatState() == HostedHeartbeatState.givenUp)
    }

    @Test("Recovers from DNS, TLS, and timeout with doubled backoff and reset on connect")
    func backoffDoublingAndRecovery() async {
        let store = InMemoryEnrolmentStore(enrolment: makeEnrolment())
        let sleeper = FakeSleeper()
        let session = FakeWebSocketSession()
        let ws = FakeWebSocketPort { attempt, _ in
            switch attempt {
            case 1: throw GatewayWebSocketError.dnsFailure
            case 2: throw GatewayWebSocketError.tlsFailure
            case 3: throw GatewayWebSocketError.timeout
            default: return session
            }
        }
        let link = makeLink(store: store, webSocket: ws, sleeper: sleeper, initialBackoffMs: 1_000, maxBackoffMs: 3_000)
        await link.start()

        await sleeper.waitForSleeps(1)
        #expect(await link.state == .failed(message: HostedFailureText.dns))
        await sleeper.wakeNext()

        await sleeper.waitForSleeps(2)
        #expect(await link.state == .failed(message: HostedFailureText.tls))
        await sleeper.wakeNext()

        await sleeper.waitForSleeps(3)
        #expect(await link.state == .failed(message: HostedFailureText.timeout))
        await sleeper.wakeNext()

        await link.waitForState { if case .asleep = $0 { return true }; return false }
        #expect(await sleeper.sleepDurations == [1_000, 2_000, 3_000])
        #expect(await ws.connects.count == 4)
        await link.stop()
    }

    @Test("NetworkSignal.retry wakes backoff, skips wait during failing connect, and leaves asleep undisturbed")
    func networkSignalRetryBehavior() async {
        let store = InMemoryEnrolmentStore(enrolment: makeEnrolment())
        let sleeper = FakeSleeper()
        let firstFailingGate = TestGate()
        let secondSession = FakeWebSocketSession()
        let ws = FakeWebSocketPort { attempt, _ in
            if attempt == 1 {
                throw GatewayWebSocketError.dnsFailure
            }
            if attempt == 2 {
                await firstFailingGate.wait()
                throw GatewayWebSocketError.dnsFailure
            }
            return secondSession
        }
        let link = makeLink(store: store, webSocket: ws, sleeper: sleeper, initialBackoffMs: 60_000, maxBackoffMs: 60_000)
        await link.start()

        await sleeper.waitForSleeps(1)
        await link.sendNetworkSignal(.none)
        #expect(await ws.connects.count == 1)

        await link.sendNetworkSignal(.retry)
        await ws.waitForConnects(2)
        await link.sendNetworkSignal(.retry)
        await firstFailingGate.open()
        await link.waitForState { if case .asleep = $0 { return true }; return false }
        #expect(await sleeper.sleepDurations == [60_000])

        await link.sendNetworkSignal(.retry)
        await link.sendNetworkSignal(.none)
        #expect(await ws.connects.count == 3)
        #expect(await secondSession.closeCalls.isEmpty)
        await link.stop()
    }

    @Test("NetworkSignal.reconnect drops open socket and lets in-flight enrolment finish")
    func networkSignalReconnectAndEnrolmentCompletion() async {
        let store = InMemoryEnrolmentStore()
        let enrolEntered = TestGate()
        let enrolRelease = TestGate()
        let enrolment = makeEnrolment()
        let http = FakeHttpPort { _, req in
            #expect(req.method == "POST")
            #expect(req.url == "https://relay.example.test/v1/enrol")
            #expect(req.headers["content-type"] == "application/json")
            await enrolEntered.open()
            await enrolRelease.wait()
            return GatewayHttpResponse(
                status: 200,
                body: "{\"id\":\"\(enrolment.id)\",\"secret\":\"\(enrolment.secret)\",\"host\":\"\(enrolment.host)\"}"
            )
        }
        let session1 = FakeWebSocketSession()
        let session2 = FakeWebSocketSession()
        let ws = FakeWebSocketPort { attempt, _ in
            attempt == 1 ? session1 : session2
        }
        let link = makeLink(store: store, http: http, webSocket: ws)
        await link.start()

        await enrolEntered.wait()
        await link.sendNetworkSignal(.reconnect)
        await enrolRelease.open()
        await link.waitForState { if case .asleep = $0 { return true }; return false }
        #expect(await http.requests.count == 1)
        #expect(await store.findEnrolment() == enrolment)
        #expect(await ws.connects.count == 1)

        await link.sendNetworkSignal(.reconnect)
        await ws.waitForConnects(2)
        await link.waitForState { if case .asleep = $0 { return true }; return false }
        await session1.waitForClose(count: 1)
        let history = await link.stateHistory
        #expect(!history.contains { if case .failed = $0 { return true }; return false })
        await link.stop()
    }

    @Test("4002 close and 401 handshake retire enrolment without re-enrolling")
    func deletedCloseAndUnauthorizedHandshakeRetire() async {
        let enrolment = makeEnrolment()
        let store1 = InMemoryEnrolmentStore(enrolment: enrolment)
        let http1 = FakeHttpPort()
        let session1 = FakeWebSocketSession()
        let ws1 = FakeWebSocketPort { _, _ in session1 }
        let clock = TestClock(nowMs: 12_345)
        let link1 = makeLink(store: store1, http: http1, webSocket: ws1, clock: clock)
        await link1.start()
        await link1.waitForState { if case .asleep = $0 { return true }; return false }
        await session1.push(.closed(code: RelayControlConstants.deletedCloseCode, reason: "deleted"))
        await link1.waitForState { $0 == .givenUp }
        #expect(await store1.findEnrolment() == nil)
        #expect(await store1.findGiveUp() == HostedGiveUpReport(atMs: 12_345, request: nil, result: .done))
        #expect(await http1.requests.isEmpty)
        await link1.stop()

        let store2 = InMemoryEnrolmentStore(enrolment: enrolment)
        let http2 = FakeHttpPort()
        let ws2 = FakeWebSocketPort { _, _ in throw GatewayWebSocketError.unauthorizedHandshake }
        let link2 = makeLink(store: store2, http: http2, webSocket: ws2, clock: clock)
        await link2.start()
        await link2.waitForState { $0 == .givenUp }
        #expect(await store2.findEnrolment() == nil)
        #expect(await store2.findGiveUp() == HostedGiveUpReport(atMs: 12_345, request: nil, result: .done))
        #expect(await http2.requests.isEmpty)
        await link2.stop()
    }

    @Test("None pass with empty store stays off; sign-in refused stops failed")
    func nonePassAndSignInRefused() async {
        let store1 = InMemoryEnrolmentStore()
        let http1 = FakeHttpPort()
        let ws1 = FakeWebSocketPort { _, _ in FakeWebSocketSession() }
        let link1 = makeLink(pass: HostedEnrolPass.none, store: store1, http: http1, webSocket: ws1)
        await link1.start()
        await link1.waitForState { $0 == .off }
        while await link1.stateHistory.isEmpty {
            await Task.yield()
        }
        #expect(await link1.stateHistory == [.off])
        #expect(await http1.requests.isEmpty)
        #expect(await ws1.connects.isEmpty)
        await link1.stop()

        let store2 = InMemoryEnrolmentStore()
        let failures = TestFailureList()
        let http2 = FakeHttpPort { _, _ in
            GatewayHttpResponse(status: 403, body: "{\"error\":\"sign_in_required\"}")
        }
        let ws2 = FakeWebSocketPort { _, _ in FakeWebSocketSession() }
        let link2 = makeLink(store: store2, http: http2, webSocket: ws2, failures: failures)
        await link2.start()
        await link2.waitForState { $0 == .failed(message: HostedEnrolmentReply.signInAgainText, isSignInRefused: true) }
        #expect(failures.items == ["Hosted enrolment sign-in refused"])
        #expect(await ws2.connects.isEmpty)
        await link2.stop()
    }

    @Test("Owner frame toggles linked state across reconnect, route clears on close/stop, and headers are sent")
    func ownerRouteAndSocketHeaders() async throws {
        let enrolment = makeEnrolment(control: "http://localhost")
        let store = InMemoryEnrolmentStore(enrolment: enrolment)
        let session1 = FakeWebSocketSession()
        let session2 = FakeWebSocketSession()
        let ws = FakeWebSocketPort { attempt, _ in attempt == 1 ? session1 : session2 }
        let headers = PhoneSocketHeaders.of(appVersion: "0.3.975", deviceName: "iPhone 17")
        let (changes, sink) = AsyncStream.makeStream(of: LinkedAccount.Change.self)
        let link = makeLink(control: "http://localhost/", store: store, webSocket: ws, initialBackoffMs: 1_000, socketHeaders: headers) { _, change in
            if case .owner = change { sink.yield(change) }
        }
        await link.start()

        await link.waitForState { $0 == .asleep(host: enrolment.host, isLinked: true) }
        let connectCall = try #require(await ws.connects.first)
        await link.sendConnectionEnded(try ConnectionRef.parse("abcd"))
        guard case .text(let text) = await session1.sentFrames.first else {
            Issue.record("Missing connection ending")
            return
        }
        #expect(try JsonValue.parseData(Data(text.utf8)) == .object(["t": .string("connection_ended"), "ref": .string("abcd")]))
        #expect(connectCall.url == "ws://localhost/v1/phone")
        #expect(connectCall.headers["authorization"] == HostedLink.bearer(for: enrolment))
        #expect(connectCall.headers[PhoneSocketHeaders.appVersionHeader] == "0.3.975")
        #expect(connectCall.headers[PhoneSocketHeaders.deviceNameHeader] == "iPhone 17")
        #expect(connectCall.headers["receptor-platform"] == "ios")
        #expect(await link.host() == enrolment.host)

        await session1.push(.frame(.text(#"{"t":"owner","linked":true,"account":"first@example.test"}"#)))
        await session1.push(.frame(.text(#"{"t":"owner","linked":"no"}"#)))
        await session1.push(.frame(.text("{\"t\":\"owner\",\"linked\":false}")))
        await link.waitForState { $0 == .asleep(host: enrolment.host, isLinked: false) }

        await session1.push(.frame(.text("{\"t\":\"route\",\"prefix\":\"../evil\"}")))
        await session1.push(.frame(.text("{\"t\":\"route\",\"prefix\":\"\(prefix)\"}")))
        await link.waitForRoute { $0 == GatewayRoute.find(prefix) }

        await session1.close(code: 1001, reason: "restart")
        await link.waitForRoute { $0 == nil }
        await link.waitForState { if case .failed = $0 { return true }; return false }
        await link.sendNetworkSignal(.retry)
        await link.waitForState { $0 == .asleep(host: enrolment.host, isLinked: false) }

        await session2.push(.frame(.text("{\"t\":\"owner\",\"linked\":true}")))
        await link.waitForState { $0 == .asleep(host: enrolment.host, isLinked: true) }
        await session2.push(.frame(.text("{\"t\":\"route\",\"prefix\":\"\(prefix)\"}")))
        await link.waitForRoute { $0 == GatewayRoute.find(prefix) }

        await link.stop()
        sink.finish()
        var received: [LinkedAccount.Change] = []
        for await change in changes { received.append(change) }
        let phone = try RelayPhoneId.parse(enrolment.id)
        let account = try #require(GatewayAccount.find("first@example.test"))
        #expect(received == [.owner(phone, .linked(account)), .owner(phone, .unlinked), .owner(phone, .linked(nil))])
        #expect(await link.route == nil)
        #expect(await link.state == .off)
    }
}
