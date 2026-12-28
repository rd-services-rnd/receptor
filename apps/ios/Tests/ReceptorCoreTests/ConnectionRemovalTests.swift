import Foundation
import Testing
@testable import ReceptorCore

struct ConnectionRemovalTests {
    enum Route: CaseIterable {
        case disconnected
        case everythingRevoked
        case wrongCodeVerifier
        case reusedRefreshToken
    }

    private final class Removals: @unchecked Sendable {
        private let lock = NSLock()
        private var removed: [RemovedConnection] = []

        func append(_ connection: RemovedConnection) { lock.withLock { removed.append(connection) } }
        func list() -> [RemovedConnection] { lock.withLock { removed } }
    }

    private let state = PhoneHttpTestState()
    private let store = InMemoryOAuthStore()
    private let removals = Removals()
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
            onRemoved: { [removals] in removals.append($0) },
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

    private func approve(client: String, target: SignInTarget = .newAgent) async throws -> (agent: Connection, code: String) {
        let reply = await server.authorize(params: [
            "client_id": client, "redirect_uri": redirectUri, "response_type": "code",
            "code_challenge": OAuthCrypto.sha256Base64Url(verifier), "code_challenge_method": "S256",
        ], clientMetadata: nil, issuer: "https://phone.example", resource: resource, source: .gateway)
        let id = try #require(reply.pendingId)
        let agent = try #require(server.decide(pendingId: id, approve: true, target: target))
        let redirect = try #require(await server.poll(pendingId: id).redirect)
        return (agent, try #require(PhoneHttpHarness.parseLocationQuery(redirect)["code"]))
    }

    private func redeem(code: String, verifier: String, client: String) async -> AuthReply {
        await server.token(
            form: ["grant_type": "authorization_code", "code": code, "client_id": client, "code_verifier": verifier],
            basic: nil,
            resource: resource
        )
    }

    private func refresh(_ token: String, client: String) async -> AuthReply {
        await server.token(
            form: ["grant_type": "refresh_token", "refresh_token": token, "client_id": client],
            basic: nil,
            resource: resource
        )
    }

    private func take(_ route: Route, agent: Connection, code: String) async throws {
        switch route {
        case .disconnected:
            server.revoke(connectionId: agent.id)
        case .everythingRevoked:
            server.revokeAll()
        case .wrongCodeVerifier:
            #expect(await redeem(code: code, verifier: String(repeating: "b", count: 50), client: agent.clientId).status == 400)
        case .reusedRefreshToken:
            let first = await redeem(code: code, verifier: verifier, client: agent.clientId)
            let used = try #require(first.body["refresh_token"]?.stringValue)
            let second = await refresh(used, client: agent.clientId)
            let next = try #require(second.body["refresh_token"]?.stringValue)
            #expect(await refresh(next, client: agent.clientId).status == 200)
            #expect(removals.list().isEmpty)
            #expect(await refresh(used, client: agent.clientId).status == 400)
        }
    }

    @Test(arguments: Route.allCases)
    func everyWayAConnectionIsRemovedIsReportedOnceWithItsRelayName(route: Route) async throws {
        let signIn = try await approve(client: register())
        let ref = try #require(signIn.agent.hostedRef)
        try await take(route, agent: signIn.agent, code: signIn.code)
        #expect(removals.list() == [RemovedConnection(id: signIn.agent.id, name: signIn.agent.name, hostedRef: ref)])
        #expect(store.findConnection(id: signIn.agent.id) == nil)
    }

    @Test func aReconnectThatKeepsItsConnectionRemovesNothing() async throws {
        let client = try await register()
        let agent = try await approve(client: client).agent
        state.advance(by: AuthServer.codeTtlMs + 1)
        let target = SignInTarget.forApproval(reconnecting: agent, clientName: "Claude")
        let again = try await approve(client: client, target: target)
        #expect(again.agent.id == agent.id)
        #expect(await redeem(code: again.code, verifier: verifier, client: client).status == 200)
        #expect(removals.list().isEmpty)
    }
}
