import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct ActivityTokenTests {
    private static let enrolment = HostedEnrolment(control: "relay.example", id: "phone-1", secret: "s3cret", host: "abc.relay.example")
    private static let token = Data(repeating: 0x5a, count: 80)
    private static let nextToken = Data(repeating: 0x7b, count: 80)

    private func buildDelivery(_ http: RecordingHttp, clock: any Clock = SystemClock()) -> ActivityTokenDelivery {
        ActivityTokenDelivery(registrar: PushTokenRegistrar(
            kind: .activity,
            http: http,
            enrolments: InMemoryEnrolmentStore(enrolment: Self.enrolment),
            controlBase: "https://relay.example",
            bundleId: "app.receptor.ios",
            environment: .production
        ), clock: clock)
    }

    @Test func aStartTokenIsSentWithExactlyFourFieldsAndTheUsualSignIn() async throws {
        let http = RecordingHttp(status: 204)
        await buildDelivery(http).send(.token(Self.token), at: .changed)

        let sent = try #require(await http.sent.first)
        #expect(sent.method == "PUT")
        #expect(sent.url == "https://relay.example/v1/phone/activity-token")
        #expect(sent.headers[HttpNames.Header.authorization] == HostedLink.bearer(for: Self.enrolment))
        let fields = try JSONDecoder().decode([String: String].self, from: Data(try #require(sent.body).utf8))
        #expect(fields == [
            "platform": "ios", "activityToken": String(repeating: "5a", count: 80), "apnsEnv": "production", "bundleId": "app.receptor.ios",
        ])
    }

    @Test func aConfirmedTokenIsNotSentAgainUntilItChanges() async {
        let http = RecordingHttp(status: 204)
        let delivery = buildDelivery(http)
        await delivery.send(.token(Self.token), at: .changed)
        await delivery.send(.token(Self.token), at: .linked)
        await delivery.send(.token(Self.token), at: .opened)
        #expect(await http.sent.count == 1)
        await delivery.send(.token(Self.nextToken), at: .changed)
        #expect(await http.sent.count == 2)
        #expect(delivery.confirmed == .token(Self.nextToken))
    }

    @Test func openingReceptorSendsATokenAgainOnceItIsOverAnHourOld() async {
        let http = RecordingHttp(status: 204)
        let clock = MovingClock(startMs: 1_000_000)
        let delivery = buildDelivery(http, clock: clock)
        await delivery.send(.token(Self.token), at: .changed)
        clock.advance(ms: ActivityTokenDelivery.resendAfterMs)
        await delivery.send(.token(Self.token), at: .opened)
        #expect(await http.sent.count == 1)
        clock.advance(ms: 1)
        await delivery.send(.token(Self.token), at: .linked)
        await delivery.send(.token(Self.token), at: .changed)
        #expect(await http.sent.count == 1)
        await delivery.send(.token(Self.token), at: .opened)
        await delivery.send(.token(Self.token), at: .opened)
        #expect(await http.sent.map(\.method) == ["PUT", "PUT"])
    }

    @Test func aTokenThatFailsToGoAgainIsSentOnceTheLinkIsReady() async {
        let http = RecordingHttp(status: 204)
        let clock = MovingClock(startMs: 1_000_000)
        let delivery = buildDelivery(http, clock: clock)
        await delivery.send(.token(Self.token), at: .changed)
        clock.advance(ms: ActivityTokenDelivery.resendAfterMs + 1)
        await http.respond(with: 503)
        await delivery.send(.token(Self.token), at: .opened)
        #expect(delivery.confirmed == nil)
        await http.respond(with: 204)
        await delivery.send(.token(Self.token), at: .linked)
        #expect(await http.sent.count == 3)
        #expect(delivery.confirmed == .token(Self.token))
    }

    @Test func turningLiveActivitiesOffIsSaidOnlyOnceHoweverLongAgo() async {
        let http = RecordingHttp(status: 204)
        let clock = MovingClock(startMs: 1_000_000)
        let delivery = buildDelivery(http, clock: clock)
        await delivery.send(.withdrawn, at: .changed)
        clock.advance(ms: ActivityTokenDelivery.resendAfterMs + 1)
        await delivery.send(.withdrawn, at: .opened)
        #expect(await http.sent.map(\.method) == ["DELETE"])
    }

    @Test func anOlderRelayIsAskedAgainOnlyWhenReceptorIsOpened() async {
        let http = RecordingHttp(status: 404)
        let delivery = buildDelivery(http)
        await delivery.send(.token(Self.token), at: .changed)
        await delivery.send(.token(Self.token), at: .linked)
        await delivery.send(.token(Self.token), at: .linked)
        #expect(await http.sent.count == 1)
        await http.respond(with: 204)
        await delivery.send(.token(Self.token), at: .opened)
        #expect(await http.sent.count == 2)
        #expect(delivery.confirmed == .token(Self.token))
    }

    @Test func aFailedSendIsTriedAgainOnceTheLinkIsReady() async {
        let http = RecordingHttp(status: 503)
        let delivery = buildDelivery(http)
        await delivery.send(.token(Self.token), at: .changed)
        #expect(delivery.confirmed == nil)
        await http.respond(with: 204)
        await delivery.send(.token(Self.token), at: .linked)
        #expect(delivery.confirmed == .token(Self.token))
    }

    @Test func turningLiveActivitiesOffAndOnAgainDeletesThenSends() async {
        let http = RecordingHttp(status: 204)
        let delivery = buildDelivery(http)
        var facts = LiveActivityFacts(startToken: Self.token, isAllowed: true)
        for isAllowed in [true, false, false, true] {
            facts.isAllowed = isAllowed
            if let wanted = facts.wantedRegistration { await delivery.send(wanted, at: .changed) }
        }
        #expect(await http.sent.map(\.method) == ["PUT", "DELETE", "PUT"])
        #expect(await http.sent.map(\.url) == Array(repeating: "https://relay.example/v1/phone/activity-token", count: 3))
        #expect(await http.sent[1].body == nil)
    }

    @Test func nothingIsSentBeforeIosGivesATokenOrSaysTheyAreOff() {
        #expect(LiveActivityFacts().wantedRegistration == nil)
        #expect(LiveActivityFacts(startToken: nil, isAllowed: true).wantedRegistration == nil)
        #expect(LiveActivityFacts(startToken: Self.token, isAllowed: nil).wantedRegistration == .token(Self.token))
        #expect(LiveActivityFacts(startToken: Self.token, isAllowed: false).wantedRegistration == .withdrawn)
    }
}
