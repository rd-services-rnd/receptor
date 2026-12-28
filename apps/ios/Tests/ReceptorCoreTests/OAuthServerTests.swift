import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private final class TestState: @unchecked Sendable {
    private let lock = NSLock()
    var nowMs: Int64 = 1_000_000
    var gateReason: String?
    var pendings: [PendingAuthorization] = []
    var execModes: [String: ExecMode] = [:]
    var audit: [String] = []

    func currentNow() -> Int64 { lock.withLock { nowMs } }
    func advance(by ms: Int64) { lock.withLock { nowMs += ms } }
    func setGate(_ reason: String?) { lock.withLock { gateReason = reason } }
    func currentGate() -> String? { lock.withLock { gateReason } }
    func addPending(_ p: PendingAuthorization) { lock.withLock { pendings.append(p) } }
    func listPendings() -> [PendingAuthorization] { lock.withLock { pendings } }
    func setExecMode(_ mode: ExecMode, for id: String) { lock.withLock { execModes[id] = mode } }
    func execMode(for id: String) -> ExecMode { lock.withLock { execModes[id] ?? .receptor } }
    func appendAudit(_ entry: String) { lock.withLock { audit.append(entry) } }
    func listAudit() -> [String] { lock.withLock { audit } }
}

private struct StateClock: Clock {
    let state: TestState
    func nowMs() -> Int64 { state.currentNow() }
}

@Suite struct OAuthServerTests {
    private let issuer = "https://phone.example"
    private let resource = "https://phone.example/mcp"
    private let redirect = "https://claude.ai/api/mcp/auth_callback"
    private let verifier = String(repeating: "a", count: 50)

    private func makeHarness(pollWaitMs: Int64 = 0) -> (AuthServer, InMemoryOAuthStore, TestState) {
        let state = TestState()
        let store = InMemoryOAuthStore()
        let window = PairingWindow(clock: StateClock(state: state))
        window.hold()
        let server = AuthServer(
            store: store,
            clock: StateClock(state: state),
            onPending: { state.addPending($0) },
            gate: { state.currentGate() },
            log: { action, detail, outcome in state.appendAudit("\(action.key):\(outcome):\(detail)") },
            ids: SystemIds.shared,
            recordInputFailure: { _ in },
            pairing: window,
            findExecMode: { state.execMode(for: $0) },
            pollWaitMs: pollWaitMs
        )
        return (server, store, state)
    }

    private func registerClient(_ server: AuthServer, redirectUri: String? = nil) async throws -> String {
        let reply = await server.register(metadata: [
            "client_name": .string("Claude"),
            "redirect_uris": .array([.string(redirectUri ?? redirect)]),
        ])
        #expect(reply.status == 201)
        return try #require(reply.body["client_id"]?.stringValue)
    }

    private func startAuth(_ server: AuthServer, clientId: String, redirectUri: String? = nil) async -> AuthorizeReply {
        await server.authorize(
            params: [
                "client_id": clientId,
                "redirect_uri": redirectUri ?? redirect,
                "response_type": "code",
                "code_challenge": OAuthCrypto.sha256Base64Url(verifier),
                "code_challenge_method": "S256",
                "state": "xyz",
                "resource": resource,
            ],
            clientMetadata: nil,
            issuer: issuer,
            resource: resource,
            source: .unreported
        )
    }

    private func queryParams(_ url: String) -> [String: String] {
        guard let qIndex = url.firstIndex(of: "?") else {
            return [:]
        }
        var map: [String: String] = [:]
        for pair in url[url.index(after: qIndex)...].split(separator: "&") {
            let parts = pair.split(separator: "=", maxSplits: 1)
            if parts.count == 2 {
                let key = String(parts[0]).replacingOccurrences(of: "+", with: " ").removingPercentEncoding ?? String(parts[0])
                let val = String(parts[1]).replacingOccurrences(of: "+", with: " ").removingPercentEncoding ?? String(parts[1])
                map[key] = val
            }
        }
        return map
    }

    @Test func fullFlowAndPrincipalAndKillSwitch() async throws {
        let (server, store, state) = makeHarness()
        let clientId = try await registerClient(server)
        let start = await startAuth(server, clientId: clientId)
        #expect(start.kind == "pending")
        #expect(state.listPendings().count == 1)
        let pendingId = try #require(start.pendingId)
        #expect(await server.poll(pendingId: pendingId).kind == "pending")

        let connection = try #require(server.decide(pendingId: pendingId, approve: true))
        let done = await server.poll(pendingId: pendingId)
        #expect(done.kind == "redirect")
        let q = queryParams(try #require(done.redirect))
        #expect(q["state"] == "xyz")
        #expect(q["iss"] == issuer)
        let code = try #require(q["code"])

        let tokens = await server.token(
            form: [
                "grant_type": "authorization_code",
                "code": code,
                "client_id": clientId,
                "redirect_uri": redirect,
                "code_verifier": verifier,
                "resource": resource,
            ],
            basic: nil,
            resource: resource
        )
        #expect(tokens.status == 200)
        let access = try #require(tokens.body["access_token"]?.stringValue)
        let principal = try #require(await server.check(accessToken: access, resource: resource))
        #expect(principal.grant == connection.grant)
        #expect(principal.execMode == .receptor)
        state.setExecMode(.shell, for: connection.id)
        #expect(await server.check(accessToken: access, resource: resource)?.execMode == .shell)
        #expect(await server.check(accessToken: access, resource: "https://other.example/mcp") == nil)

        let again = await server.token(
            form: ["grant_type": "authorization_code", "code": code, "client_id": clientId, "code_verifier": verifier],
            basic: nil,
            resource: resource
        )
        #expect(again.status == 400)

        state.setGate("Paused")
        #expect(await server.check(accessToken: access, resource: resource) == nil)
        #expect(!(await server.available()))
        let refused = await server.token(
            form: ["grant_type": "refresh_token", "refresh_token": "x", "client_id": clientId],
            basic: nil,
            resource: resource
        )
        #expect(refused.status == 503)
        state.setGate(nil)
        #expect(await server.check(accessToken: access, resource: resource) != nil)
        server.revokeAll()
        #expect(await server.check(accessToken: access, resource: resource) == nil)
        #expect(store.listConnections().isEmpty)
    }

    @Test func expiryPkceDeclineTimeoutAndReSignIn() async throws {
        let (server, store, state) = makeHarness()
        let clientId = try await registerClient(server)

        let declined = await startAuth(server, clientId: clientId)
        let declinedId = try #require(declined.pendingId)
        server.decide(pendingId: declinedId, approve: false)
        let declinedRedirect = try #require(await server.poll(pendingId: declinedId).redirect)
        #expect(queryParams(declinedRedirect)["error"] == "access_denied")

        let timedOut = await startAuth(server, clientId: clientId)
        let timedOutId = try #require(timedOut.pendingId)
        state.advance(by: AuthServer.approvalTimeoutMs + 1)
        let timedOutRedirect = try #require(await server.poll(pendingId: timedOutId).redirect)
        #expect(queryParams(timedOutRedirect)["error"] == "access_denied")

        let wrongRedirect = await server.authorize(
            params: ["client_id": clientId, "redirect_uri": "https://evil.example/cb", "response_type": "code", "code_challenge": "x", "code_challenge_method": "S256"],
            clientMetadata: nil,
            issuer: issuer,
            resource: resource,
            source: .unreported
        )
        #expect(wrongRedirect.kind == "error")

        let s1 = await startAuth(server, clientId: clientId)
        let s1Id = try #require(s1.pendingId)
        let c1 = try #require(server.decide(pendingId: s1Id, approve: true))
        let s1Redirect = try #require(await server.poll(pendingId: s1Id).redirect)
        let code1 = try #require(queryParams(s1Redirect)["code"])
        let badPkce = await server.token(
            form: ["grant_type": "authorization_code", "code": code1, "client_id": clientId, "code_verifier": String(repeating: "b", count: 50)],
            basic: nil,
            resource: resource
        )
        #expect(badPkce.status == 400)
        #expect(badPkce.body["error"]?.stringValue == "invalid_grant")

        let s2 = await startAuth(server, clientId: clientId)
        let s2Id = try #require(s2.pendingId)
        let c2 = try #require(server.decide(pendingId: s2Id, approve: true))
        #expect(c1.id != c2.id)
        #expect(store.listConnections().map(\.id) == [c2.id])
        let s2Redirect = try #require(await server.poll(pendingId: s2Id).redirect)
        let code2 = try #require(queryParams(s2Redirect)["code"])
        let tok2 = await server.token(
            form: ["grant_type": "authorization_code", "code": code2, "client_id": clientId, "code_verifier": verifier],
            basic: nil,
            resource: resource
        )
        let access2 = try #require(tok2.body["access_token"]?.stringValue)
        state.advance(by: AuthServer.accessTtlMs + 1)
        #expect(await server.check(accessToken: access2, resource: resource) == nil)
    }

    @Test func confidentialClientAndMetadataDocumentClient() async throws {
        let (server, _, _) = makeHarness()
        let reg = await server.register(metadata: [
            "redirect_uris": .array([.string("https://x.example/cb")]),
            "token_endpoint_auth_method": .string("client_secret_post"),
        ])
        let id = try #require(reg.body["client_id"]?.stringValue)
        let secret = try #require(reg.body["client_secret"]?.stringValue)

        let s1 = try #require((await startAuth(server, clientId: id, redirectUri: "https://x.example/cb")).pendingId)
        server.decide(pendingId: s1, approve: true)
        let r1 = try #require(await server.poll(pendingId: s1).redirect)
        let code1 = try #require(queryParams(r1)["code"])
        let noSecret = await server.token(
            form: ["grant_type": "authorization_code", "code": code1, "client_id": id, "code_verifier": verifier],
            basic: nil,
            resource: resource
        )
        #expect(noSecret.status == 401)

        let s2 = try #require((await startAuth(server, clientId: id, redirectUri: "https://x.example/cb")).pendingId)
        server.decide(pendingId: s2, approve: true)
        let r2 = try #require(await server.poll(pendingId: s2).redirect)
        let code2 = try #require(queryParams(r2)["code"])
        let ok = await server.token(
            form: ["grant_type": "authorization_code", "code": code2, "code_verifier": verifier],
            basic: (id, secret),
            resource: resource
        )
        #expect(ok.status == 200)

        let cid = "https://claude.ai/oauth/mcp-client.json"
        let doc: [String: JsonValue] = [
            "client_id": .string(cid),
            "client_name": .string("Claude"),
            "redirect_uris": .array([.string(redirect)]),
        ]
        let meta = await server.authorize(
            params: ["client_id": cid, "response_type": "code", "code_challenge": "c", "code_challenge_method": "S256"],
            clientMetadata: doc,
            issuer: issuer,
            resource: resource,
            source: .unreported
        )
        #expect(meta.kind == "pending")

        let forged = await server.authorize(
            params: ["client_id": cid, "response_type": "code", "code_challenge": "c", "code_challenge_method": "S256"],
            clientMetadata: ["client_id": .string("https://evil.example/x.json")],
            issuer: issuer,
            resource: resource,
            source: .unreported
        )
        #expect(forged.kind == "error")
    }

    @Test func longPollWakesOnDecisionAndDeduplicatesHandBackAudit() async throws {
        let (server, _, state) = makeHarness(pollWaitMs: AuthServer.defaultPollWaitMs)
        let clientId = try await registerClient(server)
        let pendingId = try #require((await startAuth(server, clientId: clientId)).pendingId)

        let waitTask1 = Task { await server.poll(pendingId: pendingId) }
        let waitTask2 = Task { await server.poll(pendingId: pendingId) }
        try await Task.sleep(nanoseconds: 30_000_000)
        #expect(server.decide(pendingId: pendingId, approve: true) != nil)
        let r1 = await waitTask1.value
        let r2 = await waitTask2.value
        #expect(r1.kind == "redirect")
        #expect(r1.redirect == r2.redirect)
        #expect(state.listAudit() == ["signin.handed_back:ok:Claude: the sign-in page picked up the answer"])

        state.advance(by: AuthServer.codeTtlMs + 1)
        let expired = await server.poll(pendingId: pendingId)
        #expect(expired.kind == "error")
        #expect(expired.message == PendingSignIns.expiredMessage)
    }
}
