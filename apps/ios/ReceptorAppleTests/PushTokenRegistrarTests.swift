import Foundation
import ReceptorCore
import Testing
@testable import Receptor

private struct SentRequest: Sendable {
    let method: String
    let url: String
    let headers: [String: String]
    let body: String?
}

private actor RecordingHttp: GatewayHttpPort {
    private var status: Int

    func respond(with status: Int) { self.status = status }
    private let failure: (any Error)?
    private(set) var sent: [SentRequest] = []

    init(status: Int, failure: (any Error)? = nil) {
        self.status = status
        self.failure = failure
    }

    func send(method: String, url: String, headers: [(String, String)], body: String?) async throws -> GatewayHttpResponse {
        sent.append(SentRequest(
            method: method,
            url: url,
            headers: Dictionary(headers, uniquingKeysWith: { _, last in last }),
            body: body
        ))
        if let failure {
            throw failure
        }
        return GatewayHttpResponse(status: status, body: "")
    }
}

struct PushTokenRegistrarTests {
    private static let enrolment = HostedEnrolment(control: "relay.example", id: "phone-1", secret: "s3cret", host: "abc.relay.example")
    private static let token = Data((0..<32).map { UInt8($0 * 7 % 256) })

    private func buildRegistrar(http: RecordingHttp, enrolment: HostedEnrolment? = Self.enrolment) -> PushTokenRegistrar {
        PushTokenRegistrar(
            http: http,
            enrolments: InMemoryEnrolmentStore(enrolment: enrolment),
            controlBase: "https://relay.example",
            bundleId: "app.receptor.ios",
            environment: .sandbox
        )
    }

    @Test func distributionUsesProductionPushAndDevelopmentUsesSandbox() {
        #expect(PushTokenRegistrar.environment(for: "production") == .production)
        #expect(PushTokenRegistrar.environment(for: "development") == .sandbox)
        #expect(PushTokenRegistrar.environment(for: nil) == nil)
        #expect(PushTokenRegistrar.environment(for: "unknown") == nil)
    }

    @Test func hexEncodesLowercaseTwoDigitsPerByte() {
        #expect(PushTokenRegistrar.toHex(Data([0x00, 0x0f, 0xab, 0xff])) == "000fabff")
    }

    @Test func sendsPutWithBearerAndBody() async throws {
        let http = RecordingHttp(status: 204)

        let outcome = await buildRegistrar(http: http).send(deviceToken: Self.token)

        #expect(outcome == .registered)
        let request = try #require(await http.sent.first)
        #expect(request.method == PushWakeOpenWireNames.ProvisionalEndpoint.registerPushTokenMethod)
        #expect(request.url == "https://relay.example" + PushWakeOpenWireNames.ProvisionalEndpoint.pushTokenPath)
        #expect(request.headers[HttpNames.Header.authorization] == HostedLink.bearer(for: Self.enrolment))
        #expect(request.headers[HttpNames.Header.contentType] == GatewayHttpReplyConstants.jsonContentType)
        let body = try #require(request.body)
        let fields = try #require(JSONSerialization.jsonObject(with: Data(body.utf8)) as? [String: String])
        let names = PushWakeOpenWireNames.ProvisionalPushTokenBodyField.self
        #expect(fields == [
            names.platform: PushWakeOpenWireNames.ProvisionalPushPlatform.ios,
            names.apnsToken: PushTokenRegistrar.toHex(Self.token),
            names.apnsEnv: PushWakeOpenWireNames.ProvisionalApnsEnvironment.sandbox.rawValue,
            names.bundleId: "app.receptor.ios",
        ])
    }

    @Test func withoutEnrolmentNothingIsSent() async {
        let http = RecordingHttp(status: 204)

        let outcome = await buildRegistrar(http: http, enrolment: nil).send(deviceToken: Self.token)

        #expect(outcome == .notEnrolled)
        #expect(await http.sent.isEmpty)
    }

    @Test func shortTokenIsRefusedBeforeSending() async {
        let http = RecordingHttp(status: 204)

        let outcome = await buildRegistrar(http: http).send(deviceToken: Data([1, 2, 3]))

        #expect(outcome == .invalidToken)
        #expect(await http.sent.isEmpty)
    }

    @Test func relayStatusesMapToOutcomes() {
        #expect(PushTokenRegistrar.toOutcome(status: 200) == .registered)
        #expect(PushTokenRegistrar.toOutcome(status: 201) == .registered)
        #expect(PushTokenRegistrar.toOutcome(status: 404) == .refused(status: 404))
        #expect(PushTokenRegistrar.toOutcome(status: 204) == .registered)
        #expect(PushTokenRegistrar.toOutcome(status: 401) == .unknownPhone)
        #expect(PushTokenRegistrar.toOutcome(status: 400) == .rejected)
        #expect(PushTokenRegistrar.toOutcome(status: 503) == .refused(status: 503))
    }

    @Test func transportFailureIsUnreachableWithoutRetry() async {
        let http = RecordingHttp(status: 204, failure: URLError(.notConnectedToInternet))

        let outcome = await buildRegistrar(http: http).send(deviceToken: Self.token)

        #expect(outcome == .unreachable)
        #expect(await http.sent.count == 1)
    }

    @Test func deleteSendsDeleteWithBearerAndNoBody() async throws {
        let http = RecordingHttp(status: 204)

        let outcome = await buildRegistrar(http: http).delete()

        #expect(outcome == .deleted)
        let request = try #require(await http.sent.first)
        #expect(request.method == PushWakeOpenWireNames.ProvisionalEndpoint.unregisterPushTokenMethod)
        #expect(request.method == "DELETE")
        #expect(request.url == "https://relay.example" + PushWakeOpenWireNames.ProvisionalEndpoint.pushTokenPath)
        #expect(request.headers[HttpNames.Header.authorization] == HostedLink.bearer(for: Self.enrolment))
        #expect(request.body == nil)
    }

    @Test func deleteWithoutEnrolmentSendsNothing() async {
        let http = RecordingHttp(status: 204)

        let outcome = await buildRegistrar(http: http, enrolment: nil).delete()

        #expect(outcome == .notEnrolled)
        #expect(await http.sent.isEmpty)
    }

    @Test func deleteStatusesAndFailuresMapToOutcomes() async {
        #expect(PushTokenRegistrar.toDeleteOutcome(status: 200) == .deleted)
        #expect(PushTokenRegistrar.toDeleteOutcome(status: 204) == .deleted)
        #expect(PushTokenRegistrar.toDeleteOutcome(status: 401) == .unknownPhone)
        #expect(PushTokenRegistrar.toDeleteOutcome(status: 404) == .refused(status: 404))

        let http = RecordingHttp(status: 204, failure: URLError(.notConnectedToInternet))
        #expect(await buildRegistrar(http: http).delete() == .unreachable)
    }

    @MainActor
    @Test func aRefusedLaunchRetriesOnLinkAndEveryForegroundResendsEvenAfterSuccess() async {
        let http = RecordingHttp(status: 404)
        let delivery = PushTokenDelivery(registrar: buildRegistrar(http: http))
        await delivery.send(Self.token)
        #expect(delivery.registeredToken == nil)
        await http.respond(with: 204)
        await delivery.send(Self.token, onlyIfNeeded: true)
        #expect(delivery.registeredToken == Self.token)
        await delivery.send(Self.token, onlyIfNeeded: true)
        #expect(await http.sent.count == 2)
        await delivery.send(Self.token)
        #expect(await http.sent.count == 3)
        await http.respond(with: 503)
        await delivery.send(Self.token)
        #expect(delivery.registeredToken == nil)
    }

    @MainActor
    @Test func enrolmentAndRotationSendTheLatestTokenAndGiveUpStopsDelivery() async throws {
        let http = RecordingHttp(status: 200)
        let delivery = PushTokenDelivery(registrar: buildRegistrar(http: http))
        await delivery.send(Self.token, onlyIfNeeded: true)
        let rotated = Data(Self.token.reversed())
        await delivery.send(rotated)
        #expect(delivery.registeredToken == rotated)
        let last = try #require(await http.sent.last?.body)
        #expect(last.contains(PushTokenRegistrar.toHex(rotated)))
        await delivery.delete()
        await delivery.send(rotated)
        #expect(delivery.registeredToken == nil)
        #expect(await http.sent.map(\.method) == ["PUT", "PUT", "DELETE"])
        await delivery.restore(rotated)
        #expect(delivery.registeredToken == rotated)
    }
}
