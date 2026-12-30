import Foundation
import Testing
@testable import ReceptorCore

struct ConnectionListTests {
    private struct Issued {
        let token: String
        let ref: String
    }

    private static let verifier = String(repeating: "a", count: 50)
    private static let resource = "https://phone.example/mcp"
    private let auth: AuthServer

    init() {
        let clock = PhoneHttpTestClock(state: PhoneHttpTestState())
        let window = PairingWindow(clock: clock)
        window.hold()
        auth = AuthServer(
            store: InMemoryOAuthStore(), clock: clock, onPending: { _ in }, ids: SystemIds.shared,
            recordInputFailure: { _ in }, pairing: window, pollWaitMs: 0
        )
    }

    @Test func aNewConnectionIsListedFromTheMomentItIsApproved() async throws {
        let pending = try await ask(try await register("Claude"))
        #expect(listRefs().isEmpty)

        let agent = try #require(auth.decide(pendingId: pending, approve: true))
        #expect(listRefs() == [agent.hostedRef?.value])

        let issued = try await redeem(pending, client: agent.clientId)
        #expect(listRefs() == [issued.ref])
        try await expectEveryWorkingConnectionListed([issued], working: 1)
    }

    @Test func signingInAgainListsTheOldConnectionUntilItStopsWorking() async throws {
        let client = try await register("Claude")
        let first = try await connect(client)
        let pending = try await ask(client)
        _ = try #require(auth.decide(pendingId: pending, approve: true))
        try await expectEveryWorkingConnectionListed([first], working: 1)

        let second = try await redeem(pending, client: client)

        #expect(second.ref != first.ref)
        #expect(listRefs() == [second.ref])
        try await expectEveryWorkingConnectionListed([first, second], working: 1)
    }

    @Test func removingOneAppWhileTwoOthersConnectKeepsEveryOtherOneListed() async throws {
        let kept = try await connect(try await register("Claude"))
        let removed = try await connect(try await register("ChatGPT"))
        let firstClient = try await register("Claude Code")
        let secondClient = try await register("Codex")
        let firstPending = try await ask(firstClient)
        let secondPending = try await ask(secondClient)
        _ = try #require(auth.decide(pendingId: firstPending, approve: true))
        let ended = try #require(auth.findHostedConnection(try ConnectionRef.parse(removed.ref)))

        async let removal = auth.revoke(connectionId: ended.id)
        _ = try #require(auth.decide(pendingId: secondPending, approve: true))
        async let first = redeem(firstPending, client: firstClient)
        async let second = redeem(secondPending, client: secondClient)
        let issued = try await [kept, removed, first, second]

        #expect(await removal?.value == removed.ref)
        #expect(Set(listRefs()) == Set([kept.ref, issued[2].ref, issued[3].ref]))
        try await expectEveryWorkingConnectionListed(issued, working: 3)
    }

    @Test func noListIsSentForAStoreThatIsNotWholeOrHoldsNothing() async throws {
        #expect(auth.buildHealth(isStoreWhole: true) == ["ok": .bool(true)])
        let issued = try await connect(try await register("Claude"))

        #expect(auth.buildHealth(isStoreWhole: true) == [
            "ok": .bool(true), "connections": .array([.object(["ref": .string(issued.ref)])])
        ])
        #expect(auth.buildHealth(isStoreWhole: false) == ["ok": .bool(true)])
    }

    private func expectEveryWorkingConnectionListed(_ issued: [Issued], working: Int) async throws {
        var refs: [String] = []
        for each in issued where await auth.check(accessToken: each.token, resource: Self.resource) != nil {
            refs.append(each.ref)
        }
        #expect(refs.count == working)
        #expect(Set(refs).isSubset(of: Set(listRefs())))
    }

    private func listRefs() -> [String] {
        auth.buildHealth(isStoreWhole: true)["connections"]?.arrayValue?.compactMap { $0.objectValue?["ref"]?.stringValue } ?? []
    }

    private func connect(_ client: String) async throws -> Issued {
        let pending = try await ask(client)
        _ = try #require(auth.decide(pendingId: pending, approve: true))
        return try await redeem(pending, client: client)
    }

    private func register(_ name: String) async throws -> String {
        let reply = await auth.register(metadata: [
            "client_name": .string(name), "redirect_uris": .array([.string("http://localhost:5555/callback")])
        ])
        return try #require(reply.body["client_id"]?.stringValue)
    }

    private func ask(_ client: String) async throws -> String {
        let reply = await auth.authorize(params: [
            "client_id": client, "redirect_uri": "http://localhost:5555/callback", "response_type": "code",
            "code_challenge": OAuthCrypto.sha256Base64Url(Self.verifier), "code_challenge_method": "S256"
        ], clientMetadata: nil, issuer: "https://phone.example", resource: Self.resource, source: .gateway)
        return try #require(reply.pendingId)
    }

    private func redeem(_ pending: String, client: String) async throws -> Issued {
        let redirect = try #require(await auth.poll(pendingId: pending).redirect)
        let code = try #require(PhoneHttpHarness.parseLocationQuery(redirect)["code"])
        let reply = await auth.token(form: [
            "grant_type": "authorization_code", "code": code, "client_id": client, "code_verifier": Self.verifier
        ], basic: nil, resource: Self.resource)
        return Issued(token: try #require(reply.body["access_token"]?.stringValue), ref: try #require(reply.connectionRef))
    }
}
