import Foundation
import Testing
@testable import ReceptorCore

private struct PkceVector: Decodable {
    let verifier: String
    let sha256Base64Url: String
    let sha256Hex: String
}

private struct ReplayVector: Decodable {
    let usedRefreshToken: String
    let successorAccessHash: String
    let successorRefreshHash: String
    let accessToken: String
    let refreshToken: String
    let sealedReply: String
}

private struct PkceAndReplayFixture: Decodable {
    let pkce: [PkceVector]
    let replay: [ReplayVector]
}

private final class ReplayClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    var now: Int64 = 1_000_000

    func nowMs() -> Int64 {
        lock.withLock { now }
    }

    func advance(by ms: Int64) {
        lock.withLock { now += ms }
    }
}

@Suite struct OAuthRefreshReplayTests {
    private let resource = "https://phone.example/mcp"
    private let verifier = String(repeating: "a", count: 50)

    private func makeServer(store: OAuthStore, clock: ReplayClock) -> AuthServer {
        let window = PairingWindow(clock: clock)
        window.hold()
        return AuthServer(
            store: store,
            clock: clock,
            onPending: { _ in },
            ids: SystemIds.shared,
            recordInputFailure: { _ in },
            pairing: window,
            pollWaitMs: 0
        )
    }

    private func signIn(server: AuthServer) async throws -> (clientId: String, access: String, refresh: String) {
        let reg = await server.register(metadata: [
            "client_name": .string("Claude"),
            "redirect_uris": .array([.string("https://claude.ai/cb")]),
        ])
        let clientId = try #require(reg.body["client_id"]?.stringValue)
        let start = await server.authorize(
            params: [
                "client_id": clientId,
                "redirect_uri": "https://claude.ai/cb",
                "response_type": "code",
                "code_challenge": OAuthCrypto.sha256Base64Url(verifier),
                "code_challenge_method": "S256",
                "resource": resource,
            ],
            clientMetadata: nil,
            issuer: "https://phone.example",
            resource: resource,
            source: .unreported
        )
        let pendingId = try #require(start.pendingId)
        server.decide(pendingId: pendingId, approve: true)
        let redirect = try #require(await server.poll(pendingId: pendingId).redirect)
        let code = try #require(extractQueryParam("code", from: redirect))
        let reply = await server.token(
            form: [
                "grant_type": "authorization_code",
                "code": code,
                "client_id": clientId,
                "code_verifier": verifier,
            ],
            basic: nil,
            resource: resource
        )
        return (
            clientId,
            try #require(reply.body["access_token"]?.stringValue),
            try #require(reply.body["refresh_token"]?.stringValue)
        )
    }

    private func extractQueryParam(_ name: String, from url: String) -> String? {
        guard let qIndex = url.firstIndex(of: "?") else {
            return nil
        }
        let query = url[url.index(after: qIndex)...]
        for pair in query.split(separator: "&") {
            let parts = pair.split(separator: "=", maxSplits: 1)
            if parts.count == 2, parts[0] == name {
                return String(parts[1])
            }
        }
        return nil
    }

    @Test func pkceAndReplayMatchJvmGoldenVectors() throws {
        let fixture = try VectorFiles.decode(PkceAndReplayFixture.self, from: "oauth-pkce-and-replay.json")
        for vector in fixture.pkce {
            #expect(OAuthCrypto.sha256Base64Url(vector.verifier) == vector.sha256Base64Url)
            #expect(OAuthCrypto.sha256Hex(vector.verifier) == vector.sha256Hex)
            #expect(OAuthCrypto.secretEquals(vector.sha256Base64Url, vector.sha256Base64Url))
        }
        #expect(!OAuthCrypto.secretEquals("abc", "abd"))
        #expect(!OAuthCrypto.secretEquals("abc", "ab"))

        for item in fixture.replay {
            let fromJvm = RefreshReplay(
                successorAccessHash: item.successorAccessHash,
                successorRefreshHash: item.successorRefreshHash,
                sealedReply: item.sealedReply
            )
            let opened = try #require(fromJvm.open(usedRefreshToken: item.usedRefreshToken))
            #expect(opened.accessToken == item.accessToken)
            #expect(opened.refreshToken == item.refreshToken)
            #expect(fromJvm.open(usedRefreshToken: item.usedRefreshToken + "-wrong") == nil)

            let sealed = try RefreshReplay.seal(
                usedRefreshToken: item.usedRefreshToken,
                successorAccessHash: item.successorAccessHash,
                successorRefreshHash: item.successorRefreshHash,
                reply: RefreshReplay.Reply(accessToken: item.accessToken, refreshToken: item.refreshToken)
            )
            #expect(sealed.sealedReply == item.sealedReply)
        }
    }

    @Test func lostRefreshReplyIsReplayedAndSurvivesRestartUntilSuccessorIsUsed() async throws {
        let store = InMemoryOAuthStore()
        let clock = ReplayClock()
        var server = makeServer(store: store, clock: clock)
        let first = try await signIn(server: server)

        let firstRefresh = await server.token(
            form: ["grant_type": "refresh_token", "refresh_token": first.refresh, "client_id": first.clientId],
            basic: nil,
            resource: resource
        )
        let lostAccess = try #require(firstRefresh.body["access_token"]?.stringValue)
        let lostRefresh = try #require(firstRefresh.body["refresh_token"]?.stringValue)

        clock.advance(by: 5 * 60_000)
        server = makeServer(store: store, clock: clock)
        let replayed = await server.token(
            form: ["grant_type": "refresh_token", "refresh_token": first.refresh, "client_id": first.clientId],
            basic: nil,
            resource: resource
        )
        #expect(replayed.status == 200)
        #expect(replayed.body["access_token"]?.stringValue == lostAccess)
        #expect(replayed.body["refresh_token"]?.stringValue == lostRefresh)
        #expect(replayed.body["expires_in"]?.int64Value == AuthServer.accessTtlMs / 1000 - 5 * 60)

        let stored = try #require(store.findToken(tokenHash: OAuthCrypto.sha256Hex(first.refresh)))
        let storedText = String(decoding: try JSONEncoder().encode(stored), as: UTF8.self)
        #expect(!storedText.contains(lostAccess))
        #expect(!storedText.contains(lostRefresh))
        #expect(!storedText.contains(first.refresh))

        #expect(await server.check(accessToken: lostAccess, resource: resource) != nil)
        let reuse = await server.token(
            form: ["grant_type": "refresh_token", "refresh_token": first.refresh, "client_id": first.clientId],
            basic: nil,
            resource: resource
        )
        #expect(reuse.status == 400)
        #expect(reuse.body["error_description"]?.stringValue == TokenErrors.refreshReused)
        #expect(store.listConnections().isEmpty)
        #expect(await server.check(accessToken: lostAccess, resource: resource) == nil)
    }

    @Test func concurrentRefreshesReceiveIdenticalTokens() async throws {
        let store = InMemoryOAuthStore()
        let clock = ReplayClock()
        let server = makeServer(store: store, clock: clock)
        let first = try await signIn(server: server)

        async let one = server.token(
            form: ["grant_type": "refresh_token", "refresh_token": first.refresh, "client_id": first.clientId],
            basic: nil,
            resource: resource
        )
        async let two = server.token(
            form: ["grant_type": "refresh_token", "refresh_token": first.refresh, "client_id": first.clientId],
            basic: nil,
            resource: resource
        )
        let r1 = await one
        let r2 = await two
        #expect(r1.status == 200)
        #expect(r2.status == 200)
        #expect(r1.body["access_token"] == r2.body["access_token"])
        #expect(r1.body["refresh_token"] == r2.body["refresh_token"])
        let access = try #require(r1.body["access_token"]?.stringValue)
        #expect(await server.check(accessToken: access, resource: resource) != nil)
    }
}
