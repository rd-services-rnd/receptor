import Foundation
import Testing
@testable import ReceptorCore

struct StagedReconnectTests {
    private struct SignIn {
        let agent: Connection
        let code: String
    }

    private struct Tokens {
        let access: String
        let refresh: String
    }

    enum FailedExchange: CaseIterable {
        case expired, otherClient, otherRedirect, noVerifier, wrongVerifier
    }

    private final class Replacements: @unchecked Sendable {
        private let lock = NSLock()
        private var replaced: [ReplacedSignIn] = []

        func append(_ signIn: ReplacedSignIn) { lock.withLock { replaced.append(signIn) } }
        func list() -> [ReplacedSignIn] { lock.withLock { replaced } }
    }

    private let state = PhoneHttpTestState()
    private let store = InMemoryOAuthStore()
    private let replacements = Replacements()
    private let server: AuthServer
    private let resource = "https://phone.example/mcp"
    private let redirectUri = "http://localhost:5555/callback"
    private let verifier = String(repeating: "a", count: 50)

    init() {
        let clock = PhoneHttpTestClock(state: state)
        let window = PairingWindow(clock: clock)
        window.hold()
        server = AuthServer(
            store: store,
            clock: clock,
            onPending: { _ in },
            onReplaced: { [replacements] in replacements.append($0) },
            ids: SystemIds.shared,
            recordInputFailure: { _ in },
            pairing: window,
            pollWaitMs: 0
        )
    }

    private func register() async throws -> String {
        let reply = await server.register(metadata: [
            "client_name": .string("Claude"), "redirect_uris": .array([.string(redirectUri)]),
        ])
        return try #require(reply.body["client_id"]?.stringValue)
    }

    private func approve(client: String, name: String? = nil, target: SignInTarget = .newAgent) async throws -> SignIn {
        let reply = await server.authorize(params: [
            "client_id": client, "redirect_uri": redirectUri, "response_type": "code", "resource": resource,
            "code_challenge": OAuthCrypto.sha256Base64Url(verifier), "code_challenge_method": "S256",
        ], clientMetadata: nil, issuer: "https://phone.example", resource: resource, source: .gateway)
        let id = try #require(reply.pendingId)
        let agent = try #require(server.decide(pendingId: id, approve: true, name: name, target: target))
        let redirect = try #require(await server.poll(pendingId: id).redirect)
        return SignIn(agent: agent, code: try #require(PhoneHttpHarness.parseLocationQuery(redirect)["code"]))
    }

    private func exchange(_ signIn: SignIn, changing changes: [String: String?] = [:], resource: String? = nil) async -> AuthReply {
        var form = ["grant_type": "authorization_code", "code": signIn.code, "client_id": signIn.agent.clientId,
                    "redirect_uri": redirectUri, "code_verifier": verifier]
        for (key, value) in changes { form[key] = value }
        return await server.token(form: form, basic: nil, resource: resource ?? self.resource)
    }

    private func parseTokens(_ reply: AuthReply) throws -> Tokens {
        #expect(reply.status == 200)
        return Tokens(
            access: try #require(reply.body["access_token"]?.stringValue),
            refresh: try #require(reply.body["refresh_token"]?.stringValue)
        )
    }

    private func signIn(client: String, name: String? = nil) async throws -> (agent: Connection, tokens: Tokens) {
        let approved = try await approve(client: client, name: name)
        let tokens = try parseTokens(await exchange(approved))
        return (try #require(store.findConnection(id: approved.agent.id)), tokens)
    }

    private func refresh(_ tokens: Tokens, client: String) async -> AuthReply {
        await server.token(form: ["grant_type": "refresh_token", "refresh_token": tokens.refresh, "client_id": client],
                           basic: nil, resource: resource)
    }

    private func expectStillSignedIn(_ agent: Connection, _ tokens: Tokens) async {
        #expect(store.findConnection(id: agent.id) == agent)
        #expect(await server.check(accessToken: tokens.access, resource: resource)?.grant == agent.grant)
        #expect(await refresh(tokens, client: agent.clientId).status == 200)
        #expect(replacements.list().isEmpty)
    }

    @Test func approvingAConnectedAppLeavesItsSignInWorking() async throws {
        let client = try await register()
        let old = try await signIn(client: client)

        let staged = try await approve(client: client)

        #expect(staged.agent.id == old.agent.id)
        #expect(staged.agent.grant != old.agent.grant)
        await expectStillSignedIn(old.agent, old.tokens)
    }

    @Test func theCodeExchangeActivatesTheReplacementAndEndsTheOldTokens() async throws {
        let client = try await register()
        let old = try await signIn(client: client, name: "Work")
        let staged = try await approve(client: client, name: "Claude")
        state.advance(by: 5_000)
        server.recordCallUse(connectionId: old.agent.id)
        _ = server.update(connectionId: old.agent.id) { $0.with(name: "Laptop") }

        let reply = await exchange(staged)
        let new = try parseTokens(reply)

        let active = try #require(store.findConnection(id: old.agent.id))
        #expect(store.listConnections() == [active])
        #expect(active.grant == staged.agent.grant)
        #expect(active.name == "Laptop")
        #expect(active.lastUsedAt == state.currentNow())
        #expect(active.signedInAt == state.currentNow())
        #expect(active.createdAt == old.agent.createdAt)
        #expect(reply.connectionRef == staged.agent.hostedRef?.value)
        #expect(await server.check(accessToken: old.tokens.access, resource: resource) == nil)
        #expect(await refresh(old.tokens, client: client).status == 400)
        #expect(await server.check(accessToken: new.access, resource: resource)?.grant == active.grant)
        #expect(await refresh(new, client: client).status == 200)
        #expect(replacements.list() == [ReplacedSignIn(connectionId: active.id, endedRef: nil)])
    }

    @Test func theOwnerIsToldASignInIsUnfinishedOnlyOnceItsCodeHasStoppedWorking() async throws {
        let client = try await register()
        let staged = try await approve(client: client)
        let approvedAtMs = state.currentNow()
        func decide(isSignedIn: Bool) -> SignInCompletion {
            SignInCompletion.decide(isSignedIn ? .connected : .approved, approvedAtMs: approvedAtMs, returnedAtMs: approvedAtMs, nowMs: state.currentNow())
        }

        state.advance(by: AuthServer.codeTtlMs)
        #expect(decide(isSignedIn: false) == .waiting(checkAgainInMs: 1))
        #expect(await exchange(staged).status == 200)

        state.advance(by: 1)
        let signedInAt = store.findConnection(id: staged.agent.id)?.signedInAt
        #expect(decide(isSignedIn: signedInAt != nil) == .finished)
        #expect(decide(isSignedIn: false) == .unfinished)
    }

    @Test(arguments: FailedExchange.allCases)
    func aFailedExchangeDropsTheReplacementAndKeepsTheOldSignIn(failure: FailedExchange) async throws {
        let client = try await register()
        let old = try await signIn(client: client)
        let staged = try await approve(client: client)
        let other = try await register()

        let reply = switch failure {
        case .expired:
            await exchangeAfterExpiry(staged)
        case .otherClient:
            await exchange(staged, changing: ["client_id": other])
        case .otherRedirect:
            await exchange(staged, changing: ["redirect_uri": "http://localhost:6666/callback"])
        case .noVerifier:
            await exchange(staged, changing: ["code_verifier": nil])
        case .wrongVerifier:
            await exchange(staged, changing: ["code_verifier": String(repeating: "b", count: 50)])
        }

        #expect(reply.status == 400)
        #expect(await exchange(staged).status == 400)
        await expectStillSignedIn(old.agent, old.tokens)
    }

    private func exchangeAfterExpiry(_ staged: SignIn) async -> AuthReply {
        state.advance(by: AuthServer.codeTtlMs + 1)
        return await exchange(staged)
    }

    @Test func aStagedCodeSentForAnotherAddressCanStillBeUsedAtItsOwn() async throws {
        let client = try await register()
        let old = try await signIn(client: client)
        let staged = try await approve(client: client)

        let refused = await exchange(staged, resource: "https://other.example/mcp")

        #expect(refused.body["error_description"]?.stringValue == TokenErrors.issuedElsewhere)
        #expect(store.findConnection(id: old.agent.id) == old.agent)
        #expect(await exchange(staged).status == 200)
    }

    @Test func aStagedCodeWorksOnce() async throws {
        let client = try await register()
        _ = try await signIn(client: client)
        let staged = try await approve(client: client)
        let new = try parseTokens(await exchange(staged))

        #expect(await exchange(staged).status == 400)

        #expect(await server.check(accessToken: new.access, resource: resource)?.grant == staged.agent.grant)
    }

    @Test func aStagedCodeIsRefusedOnceItsConnectionIsRemoved() async throws {
        let client = try await register()
        let old = try await signIn(client: client)
        let staged = try await approve(client: client)

        server.revoke(connectionId: old.agent.id)

        #expect(await exchange(staged).body["error_description"]?.stringValue == TokenErrors.connectionRevoked)
        #expect(store.listConnections().isEmpty)
    }

    @Test func theSecondOfTwoStagedCodesIsRefusedOnceTheFirstIsActive() async throws {
        let client = try await register()
        _ = try await signIn(client: client)
        let first = try await approve(client: client)
        let second = try await approve(client: client)
        let new = try parseTokens(await exchange(first))

        #expect(await exchange(second).body["error_description"]?.stringValue == TokenErrors.connectionRevoked)

        #expect(await server.check(accessToken: new.access, resource: resource)?.grant == first.agent.grant)
    }

    @Test func aRelaySignOutDropsTheStagedReplacement() async throws {
        let client = try await register()
        let old = try await signIn(client: client)
        let staged = try await approve(client: client)

        #expect(server.signOut(try #require(old.agent.hostedRef)) == old.agent)

        #expect(await exchange(staged).status == 400)
        #expect(!server.isSignedIn(connectionId: old.agent.id))
        #expect(store.findConnection(id: old.agent.id) == old.agent)
    }

    @Test func aReconnectLeavesOtherConnectionsOfTheClientAlone() async throws {
        let client = try await register()
        let old = try await signIn(client: client)
        let sibling = Connection(
            id: "sibling", clientId: client, clientName: "Claude", redirectUri: redirectUri, grant: "rg_sibling",
            createdAt: 1, lastUsedAt: 1, name: "Claude 2", path: old.agent.path
        )
        store.saveConnection(sibling)

        let staged = try await approve(client: client)
        #expect(staged.agent.id == old.agent.id)
        #expect(await exchange(staged).status == 200)

        #expect(store.findConnection(id: sibling.id) == sibling)
    }

    @Test func aSignedOutAgentOfAnotherClientIsReplacedOnlyAtTheExchange() async throws {
        let old = try await signIn(client: register())
        state.advance(by: AuthServer.refreshTtlMs + 1)
        let client = try await register()

        let staged = try await approve(client: client, target: .replace(connectionId: old.agent.id))
        #expect(store.listConnections() == [old.agent])

        #expect(await exchange(staged).status == 200)
        #expect(store.listConnections().map(\.clientId) == [client])
        #expect(replacements.list() == [ReplacedSignIn(connectionId: old.agent.id, endedRef: old.agent.hostedRef)])
    }

    @Test func aFirstSignInStillSavesItsConnectionAtApprove() async throws {
        let first = try await approve(client: register())

        #expect(store.findConnection(id: first.agent.id) == first.agent)
        #expect(server.isSignedIn(connectionId: first.agent.id))
        #expect(await exchange(first).status == 200)
        #expect(replacements.list().isEmpty)
    }
}
