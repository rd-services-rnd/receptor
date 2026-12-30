import Foundation
import Testing
@testable import ReceptorCore

struct AgentSignInTests {
    private let state = PhoneHttpTestState()
    private let resource = "https://phone.example/mcp"
    private let verifier = String(repeating: "a", count: 50)

    private func register(_ server: AuthServer, port: Int) async throws -> String {
        let registered = await server.register(metadata: [
            "client_name": .string("Claude"),
            "redirect_uris": .array([.string("http://localhost:\(port)/callback")])
        ])
        return try #require(registered.body["client_id"]?.stringValue)
    }

    private func pending(_ server: AuthServer, port: Int) async throws -> String {
        try await pending(server, port: port, client: register(server, port: port))
    }

    private func pending(_ server: AuthServer, port: Int, client: String) async throws -> String {
        let uri = "http://localhost:\(port)/callback"
        let reply = await server.authorize(params: [
            "client_id": client, "redirect_uri": uri, "response_type": "code",
            "code_challenge": OAuthCrypto.sha256Base64Url(verifier), "code_challenge_method": "S256"
        ], clientMetadata: nil, issuer: "https://phone.example", resource: resource, source: .gateway)
        return try #require(reply.pendingId)
    }

    private func exchange(_ server: AuthServer, pendingId: String, client: String) async throws -> AuthReply {
        let redirect = try #require(await server.poll(pendingId: pendingId).redirect)
        let code = try #require(PhoneHttpHarness.parseLocationQuery(redirect)["code"])
        return await server.token(form: ["grant_type": "authorization_code", "code": code,
                                         "client_id": client, "code_verifier": verifier],
                                  basic: nil, resource: resource)
    }

    private func server() -> AuthServer {
        let clock = PhoneHttpTestClock(state: state)
        let window = PairingWindow(clock: clock)
        window.hold()
        return AuthServer(store: InMemoryOAuthStore(), clock: clock, onPending: { _ in }, ids: SystemIds.shared,
                          recordInputFailure: { _ in }, pairing: window, pollWaitMs: 0)
    }

    @Test func reconnectWithFreshClientRegistrationKeepsOneAgent() async throws {
        let auth = server()
        let first = try await pending(auth, port: 5555)
        let old = try #require(auth.decide(pendingId: first, approve: true, name: "Work"))
        state.advance(by: AuthServer.codeTtlMs + 1)
        #expect(!auth.isSignedIn(connectionId: old.id))
        let second = try await pending(auth, port: 6666)
        var savedId: String?
        let target = SignInTarget.forApproval(reconnecting: old, clientName: "Claude")
        #expect(SignInTarget.forApproval(reconnecting: old, clientName: "Claude Code") == .newAgent)
        #expect(SignInTarget.forApproval(reconnecting: nil, clientName: "Claude") == .newAgent)
        let fresh = try #require(auth.decide(pendingId: second, approve: true, name: "Claude", target: target) {
            savedId = $0.id
            return true
        })
        #expect(savedId == old.id)
        #expect(fresh.id == old.id)
        #expect(fresh.name == "Work")
        #expect(auth.listConnections().count == 1)
        #expect(try await exchange(auth, pendingId: second, client: fresh.clientId).status == 200)
        let oldRef = try #require(old.hostedRef)
        #expect(auth.signOut(oldRef) == nil)
        #expect(auth.isSignedIn(connectionId: fresh.id))
        let third = try await pending(auth, port: 7777)
        #expect(auth.decide(pendingId: third, approve: true, target: target) == nil)
        #expect(auth.listConnections().count == 1)
    }

    @Test func aHostedRefNamesItsConnectionSignedInOrNotAndNeverALaterGrant() async throws {
        let auth = server()
        let first = try await pending(auth, port: 5555)
        let agent = try #require(auth.decide(pendingId: first, approve: true))
        let ref = try #require(agent.hostedRef)
        #expect(auth.findHostedConnection(ref) == agent)
        #expect(auth.signOut(ref) == agent)
        #expect(auth.findHostedConnection(ref) == agent)
        let target = SignInTarget.forApproval(reconnecting: agent, clientName: "Claude")
        let second = try await pending(auth, port: 6666)
        let fresh = try #require(auth.decide(pendingId: second, approve: true, target: target))
        #expect(fresh.id == agent.id)
        #expect(auth.findHostedConnection(ref) == agent)
        #expect(try await exchange(auth, pendingId: second, client: fresh.clientId).status == 200)
        #expect(auth.findHostedConnection(ref) == nil)
    }

    @Test func reconnectCannotIssueACodeIfTheReviewedPermissionsWereNotSaved() async throws {
        let auth = server()
        let first = try await pending(auth, port: 5555)
        let old = try #require(auth.decide(pendingId: first, approve: true))
        state.advance(by: AuthServer.codeTtlMs + 1)
        let second = try await pending(auth, port: 6666)
        let target = SignInTarget.forApproval(reconnecting: old, clientName: old.clientName)
        let refused = auth.decide(pendingId: second, approve: true, target: target) { _ in false }
        #expect(refused == nil)
        #expect(auth.listConnections() == [old])
        #expect(!auth.isSignedIn(connectionId: old.id))
    }

    @Test func unfinishedApprovalSignsOutWhenTheCodeExpires() async throws {
        let auth = server()
        let id = try await pending(auth, port: 5555)
        let agent = try #require(auth.decide(pendingId: id, approve: true))
        #expect(auth.agentSignIn(agent.id, isPaused: false) == .active)
        state.advance(by: AuthServer.codeTtlMs + 1)
        #expect(auth.agentSignIn(agent.id, isPaused: false) == .signedOut)
    }

    @Test(arguments: [true, false])
    func signedOutAfterRemoteSignOutOrRefreshExpiry(remote: Bool) async throws {
        let auth = server()
        let id = try await pending(auth, port: 5555)
        let agent = try #require(auth.decide(pendingId: id, approve: true))
        #expect(try await exchange(auth, pendingId: id, client: agent.clientId).status == 200)
        #expect(auth.agentSignIn(agent.id, isPaused: false) == .active)
        #expect(auth.agentSignIn(agent.id, isPaused: true) == .paused)
        if remote {
            let ref = try #require(agent.hostedRef)
            #expect(auth.signOut(ref)?.id == agent.id)
        } else {
            state.advance(by: AuthServer.refreshTtlMs + 1)
        }
        #expect(auth.agentSignIn(agent.id, isPaused: false) == .signedOut)
        #expect(auth.agentSignIn(agent.id, isPaused: true) == .signedOut)
        #expect(auth.listConnections().map(\.id) == [agent.id])
    }

    @Test func delayedSignOutClearsExpiredCredentialsOnlyForItsOwnGrant() async throws {
        let auth = server()
        let id = try await pending(auth, port: 5555)
        let agent = try #require(auth.decide(pendingId: id, approve: true))
        let ref = try #require(agent.hostedRef)
        state.advance(by: AuthServer.codeTtlMs + 1)
        #expect(!auth.isSignedIn(connectionId: agent.id))
        #expect(auth.signOut(ref) == nil)
        state.advance(by: -AuthServer.codeTtlMs)
        #expect(!auth.isSignedIn(connectionId: agent.id))
        #expect(auth.listConnections() == [agent])
    }

    @Test func healthListsEveryHostedConnectionButNeverAnEmptyListForAStoreItCouldNotRead() async throws {
        let auth = server()
        #expect(auth.buildHealth(isStoreRead: true)["connections"] == .array([]))
        let id = try await pending(auth, port: 5555)
        let agent = try #require(auth.decide(pendingId: id, approve: true))
        let ref = try #require(agent.hostedRef)

        #expect(auth.buildHealth(isStoreRead: true) == [
            "ok": .bool(true), "connections": .array([.object(["ref": .string(ref.value)])])
        ])
        #expect(auth.buildHealth(isStoreRead: false) == ["ok": .bool(true)])
    }

    @Test func pausedAndSignedOutCountsOnlyOnce() {
        let both = AgentSignIn(isSignedIn: false, isPaused: true)
        let counts = AgentSignIn.counts([.active, .paused, both])
        #expect(counts.active == 1)
        #expect(counts.paused == 1)
        #expect(counts.signedOut == 1)
    }
}
