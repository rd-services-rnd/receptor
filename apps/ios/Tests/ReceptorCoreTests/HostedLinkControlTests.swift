import Foundation
import Testing
@testable import ReceptorCore

private enum ControlHttpError: Error {
    case unreachable
}

@Suite("HostedLink control calls")
struct HostedLinkControlTests {
    private let requestToken = "AbCdEfGhIjKlMnOpQrSt_-"

    private func makeEnrolment(control: String = "relay.example.test") -> HostedEnrolment {
        HostedEnrolment(
            control: control,
            id: "0123456789ab",
            secret: String(repeating: "a", count: 64),
            host: "0123456789ab.example.test"
        )
    }

    private func makeLink(
        control: String = "https://relay.example.test/",
        store: any GatewayEnrolmentStore,
        http: any GatewayHttpPort,
        clock: any Clock = TestClock(nowMs: 9_000),
        failures: TestFailureList = TestFailureList()
    ) -> HostedLink {
        let gateway = GatewayLink(
            handler: NoOpRequestHandler(),
            reportUsageLimit: { _ in },
            recordFailure: { failures.add($0) }
        )
        return HostedLink(
            control: control,
            pass: .none,
            store: store,
            gateway: gateway,
            http: http,
            webSocket: FakeWebSocketPort { _, _ in FakeWebSocketSession() },
            clock: clock,
            recordFailure: { failures.add($0) }
        )
    }

    @Test("giveUp deletes /v1/phone on 204 and 401 and keeps enrolment on 500 or error")
    func giveUpOutcomes() async {
        let enrolment = makeEnrolment()
        let bearer = HostedLink.bearer(for: enrolment)

        let store204 = InMemoryEnrolmentStore(enrolment: enrolment)
        let http204 = FakeHttpPort { _, _ in GatewayHttpResponse(status: 204, body: "") }
        let link204 = makeLink(store: store204, http: http204)
        await link204.giveUp(request: requestToken)
        #expect(await http204.requests == [StubHttpRequest(method: "DELETE", url: "https://relay.example.test/v1/phone", headers: ["authorization": bearer], body: nil)])
        #expect(await store204.findEnrolment() == nil)
        #expect(await link204.state == .givenUp)
        #expect(await store204.findGiveUp() == HostedGiveUpReport(atMs: 9_000, request: requestToken, result: .done))

        let store401 = InMemoryEnrolmentStore(enrolment: enrolment)
        let http401 = FakeHttpPort { _, _ in GatewayHttpResponse(status: 401, body: "") }
        let link401 = makeLink(store: store401, http: http401)
        await link401.giveUp(request: requestToken)
        #expect(await store401.findEnrolment() == nil)
        #expect(await link401.state == .givenUp)

        let store500 = InMemoryEnrolmentStore(enrolment: enrolment)
        let http500 = FakeHttpPort { _, _ in GatewayHttpResponse(status: 500, body: "") }
        let link500 = makeLink(store: store500, http: http500)
        await link500.giveUp(request: requestToken)
        #expect(await store500.findEnrolment() == enrolment)
        #expect(await link500.state == .failed(message: "Couldn't reach Receptor's servers to remove this phone. Try again."))
        #expect(await store500.findGiveUp() == HostedGiveUpReport(atMs: 9_000, request: requestToken, result: .failed))

        let storeErr = InMemoryEnrolmentStore(enrolment: enrolment)
        let failures = TestFailureList()
        let httpErr = FakeHttpPort { _, _ in throw ControlHttpError.unreachable }
        let linkErr = makeLink(store: storeErr, http: httpErr, failures: failures)
        await linkErr.giveUp(request: requestToken, deviceNoun: "iPad")
        #expect(await storeErr.findEnrolment() == enrolment)
        #expect(await linkErr.state == .failed(message: "Couldn't reach Receptor's servers to remove this iPad. Try again."))
        #expect(failures.items == ["Hosted address give-up failed"])

        let emptyStore = InMemoryEnrolmentStore()
        let emptyHttp = FakeHttpPort()
        let emptyLink = makeLink(store: emptyStore, http: emptyHttp)
        await emptyLink.giveUp(request: requestToken)
        #expect(await emptyHttp.requests.isEmpty)
        #expect(await emptyLink.state == .givenUp)
        #expect(await emptyStore.findGiveUp() == HostedGiveUpReport(atMs: 9_000, request: requestToken, result: .done))
    }

    @Test("giveUpWithoutLink and acknowledgeGiveUp manage reports cleanly")
    func giveUpWithoutLinkAndAcknowledge() async {
        let enrolment = makeEnrolment()
        let clock = TestClock(nowMs: 42_000)

        let storeOk = InMemoryEnrolmentStore(enrolment: enrolment)
        let httpOk = FakeHttpPort { _, _ in GatewayHttpResponse(status: 204, body: "") }
        let ok = await HostedLink.giveUpWithoutLink(store: storeOk, request: requestToken, clock: clock, http: httpOk, recordFailure: { _ in })
        #expect(ok)
        #expect(await storeOk.findEnrolment() == nil)
        #expect(await storeOk.findGiveUp() == HostedGiveUpReport(atMs: 42_000, request: requestToken, result: .done))
        #expect(await httpOk.requests.first?.method == "DELETE")
        #expect(await httpOk.requests.first?.url == "https://relay.example.test/v1/phone")

        let storeEmpty = InMemoryEnrolmentStore()
        let emptyOk = await HostedLink.giveUpWithoutLink(store: storeEmpty, request: requestToken, clock: clock, http: FakeHttpPort(), recordFailure: { _ in })
        #expect(emptyOk)
        #expect(await storeEmpty.findGiveUp() == HostedGiveUpReport(atMs: 42_000, request: requestToken, result: .done))

        let storeFail = InMemoryEnrolmentStore(enrolment: enrolment)
        let httpFail = FakeHttpPort { _, _ in GatewayHttpResponse(status: 500, body: "") }
        let failOk = await HostedLink.giveUpWithoutLink(store: storeFail, request: requestToken, clock: clock, http: httpFail, recordFailure: { _ in })
        #expect(!failOk)
        #expect(await storeFail.findEnrolment() == enrolment)
        #expect(await storeFail.findGiveUp() == HostedGiveUpReport(atMs: 42_000, request: requestToken, result: .failed))

        let ackStore = InMemoryEnrolmentStore(giveUp: HostedGiveUpReport(atMs: 7, request: nil, result: .done))
        await HostedLink.acknowledgeGiveUp(store: ackStore, seenAtMs: 6)
        #expect(await ackStore.findGiveUp()?.atMs == 7)
        await HostedLink.acknowledgeGiveUp(store: ackStore, seenAtMs: nil)
        #expect(await ackStore.findGiveUp()?.atMs == 7)
        await HostedLink.acknowledgeGiveUp(store: ackStore, seenAtMs: 7)
        #expect(await ackStore.findGiveUp() == nil)
    }

    @Test("createLinkCode sends POST /v1/phone/link-code with bearer and parses replies")
    func createLinkCode() async {
        let enrolment = makeEnrolment()
        let store = InMemoryEnrolmentStore(enrolment: enrolment)
        let http = FakeHttpPort { attempt, _ in
            switch attempt {
            case 1: GatewayHttpResponse(status: 200, body: "{\"code\":\"ABCD-EFGH-JKMN\",\"expiresInSeconds\":600}")
            case 2: GatewayHttpResponse(status: 401, body: "")
            case 3: GatewayHttpResponse(status: 404, body: "")
            default: throw ControlHttpError.unreachable
            }
        }
        let failures = TestFailureList()
        let link = makeLink(store: store, http: http, failures: failures)

        let issued = await link.createLinkCode()
        #expect(issued == .issued(GatewayLinkCode.Issued(code: "ABCD-EFGH-JKMN", expiresInSeconds: 600)))
        #expect(await http.requests.first == StubHttpRequest(
            method: "POST",
            url: "https://relay.example.test/v1/phone/link-code",
            headers: ["authorization": HostedLink.bearer(for: enrolment)],
            body: nil
        ))
        #expect(await link.createLinkCode() == .refused)
        #expect(await link.createLinkCode() == .gatewayOff)
        #expect(await link.createLinkCode() == .failed)
        #expect(failures.items.contains("Gateway link code request failed"))

        let unEnrolled = makeLink(store: InMemoryEnrolmentStore(), http: http, failures: failures)
        #expect(await unEnrolled.createLinkCode() == .failed)
        #expect(failures.items.contains("Gateway link code asked before enrolment"))
    }
}
