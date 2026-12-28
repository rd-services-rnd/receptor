import Foundation
import Testing
@testable import ReceptorCore

private final class MutableClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var now: Int64

    init(_ initial: Int64) {
        self.now = initial
    }

    func nowMs() -> Int64 { lock.withLock { now } }
    func advance(by ms: Int64) { lock.withLock { now += ms } }
}

@Suite struct OAuthInputAndReplaceTests {
    private let issuer = "https://phone.example"
    private let resource = "https://phone.example/mcp"
    private let verifier = String(repeating: "a", count: 50)

    @Test func basicCredentialsAndMetadataBodyAndInputsParseAsExpected() throws {
        var failures: [String] = []
        func basic(_ raw: String) -> String {
            "Basic " + Data(raw.utf8).base64EncodedString()
        }

        #expect(try BasicCredentials.parse(nil, recordInputFailure: { failures.append($0) }) == nil)
        #expect(try BasicCredentials.parse("", recordInputFailure: { failures.append($0) }) == nil)
        #expect(try BasicCredentials.parse("Bearer x", recordInputFailure: { failures.append($0) }) == nil)
        #expect(try BasicCredentials.parse(basic("no-colon"), recordInputFailure: { failures.append($0) }) == nil)
        #expect(try BasicCredentials.parse(basic(":"), recordInputFailure: { failures.append($0) })?.toPair() ?? ("!", "!") == ("", ""))
        #expect(try BasicCredentials.parse(basic("a:b:c"), recordInputFailure: { failures.append($0) })?.toPair() ?? ("", "") == ("a", "b:c"))
        #expect(try BasicCredentials.parse(basic("a%3Ab:c+d%2B"), recordInputFailure: { failures.append($0) })?.toPair() ?? ("", "") == ("a:b", "c d+"))
        #expect(failures.isEmpty)

        #expect(throws: OAuthInputError.invalidPercentEncoding) {
            _ = try BasicCredentials.parse(basic("%:secret"), recordInputFailure: { failures.append($0) })
        }
        #expect(try BasicCredentials.parse("Basic invalid!", recordInputFailure: { failures.append($0) }) == nil)
        #expect(failures == ["Invalid OAuth Basic encoding"])

        failures.removeAll()
        for text in ["null", "true", "17", "\"text\"", "[]"] {
            #expect(ClientMetadataBody.parse(text, recordInputFailure: { failures.append($0) }) == .invalid)
        }
        #expect(failures.isEmpty)
        #expect(ClientMetadataBody.parse("not json", recordInputFailure: { failures.append($0) }) == .invalid)
        #expect(failures == ["Invalid OAuth client metadata JSON"])

        let regInput = RegistrationInput.parse(
            [
                "redirect_uris": .array([.null, .object([:]), .string("com.example:callback")]),
                "client_name": .bool(false),
            ],
            recordInputFailure: { _ in }
        )
        #expect(regInput == .client(redirectUris: ["com.example:callback"], authMethod: "none", name: "false"))

        let boundaryDoubleReg = RegistrationInput.parse(
            [
                "redirect_uris": .array([.string("https://client.example/cb")]),
                "client_name": .double(9_223_372_036_854_775_808.0),
            ],
            recordInputFailure: { _ in }
        )
        #expect(
            boundaryDoubleReg == .client(
                redirectUris: ["https://client.example/cb"],
                authMethod: "none",
                name: String(9_223_372_036_854_775_808.0)
            )
        )

        let tokenInput = TokenInput.parse(
            form: [
                "client_id": "form",
                "client_secret": "form-secret",
                "grant_type": "authorization_code",
                "code": "",
                "redirect_uri": "",
                "resource": "resource/",
            ],
            basic: ("", ""),
            resource: "resource"
        )
        #expect(tokenInput.clientId == "")
        #expect(tokenInput.secret == "")
        #expect(tokenInput.isResourceAllowed)
        #expect(tokenInput.grant == .code(code: "", redirectUri: "", verifier: .missing))
    }

    @Test func signInPathAndReplacementPreserveAgentAndDropOldTokens() async throws {
        let clock = MutableClock(1_000_000)
        let store = InMemoryOAuthStore()
        let window = PairingWindow(clock: clock)
        window.hold()
        let server = AuthServer(
            store: store,
            clock: clock,
            onPending: { _ in },
            ids: SystemIds.shared,
            recordInputFailure: { _ in },
            pairing: window,
            pollWaitMs: 0
        )

        let r1 = await server.register(metadata: [
            "client_name": .string("Claude Code"),
            "redirect_uris": .array([.string("http://localhost:5555/callback")]),
        ])
        let c1Id = try #require(r1.body["client_id"]?.stringValue)
        let p1 = try #require((await server.authorize(
            params: [
                "client_id": c1Id,
                "redirect_uri": "http://localhost:5555/callback",
                "response_type": "code",
                "code_challenge": OAuthCrypto.sha256Base64Url(verifier),
                "code_challenge_method": "S256",
            ],
            clientMetadata: nil,
            issuer: issuer,
            resource: resource,
            source: .gateway
        )).pendingId)
        let old = try #require(server.decide(pendingId: p1, approve: true, via: "Your Receptor address"))
        #expect(old.path == .receptorAddress)
        let oldRedirect = try #require(await server.poll(pendingId: p1).redirect)
        let oldCode = String(oldRedirect.split(separator: "code=")[1].split(separator: "&")[0])
        let oldTokens = await server.token(
            form: ["grant_type": "authorization_code", "code": oldCode, "client_id": c1Id, "code_verifier": verifier],
            basic: nil,
            resource: resource
        )
        let oldAccess = try #require(oldTokens.body["access_token"]?.stringValue)
        let oldRefresh = try #require(oldTokens.body["refresh_token"]?.stringValue)

        clock.advance(by: 5_000)
        server.recordCallUse(connectionId: old.id)
        let lastCallMs = clock.nowMs()
        _ = server.update(connectionId: old.id) { conn in
            Connection(
                id: conn.id,
                clientId: conn.clientId,
                clientName: conn.clientName,
                redirectUri: conn.redirectUri,
                grant: conn.grant,
                createdAt: conn.createdAt,
                lastUsedAt: conn.lastUsedAt,
                signedInAt: conn.signedInAt,
                name: "Work laptop",
                via: conn.via,
                path: conn.path
            )
        }

        clock.advance(by: AuthServer.refreshTtlMs + 1)
        #expect(!server.isSignedIn(connectionId: old.id))

        let r2 = await server.register(metadata: [
            "client_name": .string("Claude Code"),
            "redirect_uris": .array([.string("http://localhost:6666/callback")]),
        ])
        let c2Id = try #require(r2.body["client_id"]?.stringValue)
        let p2 = try #require((await server.authorize(
            params: [
                "client_id": c2Id,
                "redirect_uri": "http://localhost:6666/callback",
                "response_type": "code",
                "code_challenge": OAuthCrypto.sha256Base64Url(verifier),
                "code_challenge_method": "S256",
            ],
            clientMetadata: nil,
            issuer: issuer,
            resource: resource,
            source: .ofPeer("100.64.0.9")
        )).pendingId)

        let replaced = try #require(server.decide(
            pendingId: p2,
            approve: true,
            via: "Tailnet",
            target: .replace(connectionId: old.id)
        ))
        #expect(replaced.id == old.id)
        #expect(replaced.name == "Work laptop")
        #expect(replaced.lastUsedAt == lastCallMs)
        #expect(replaced.path == .tailnet(peer: "100.64.0.9"))
        #expect(replaced.grant != old.grant)
        let redirect = try #require(await server.poll(pendingId: p2).redirect)
        let code = String(redirect.split(separator: "code=")[1].split(separator: "&")[0])
        let tokens = await server.token(
            form: ["grant_type": "authorization_code", "code": code, "client_id": c2Id, "code_verifier": verifier],
            basic: nil,
            resource: resource
        )
        #expect(tokens.status == 200)
        #expect(store.findConnection(id: old.id) == replaced.with(signedInAt: .some(clock.nowMs())))
        #expect(store.findToken(tokenHash: OAuthCrypto.sha256Hex(oldAccess)) == nil)
        #expect(store.findToken(tokenHash: OAuthCrypto.sha256Hex(oldRefresh)) == nil)
        #expect(await server.check(accessToken: oldAccess, resource: resource) == nil)
    }

    @Test func tokenResourceBindingRefusesOtherAddressWithoutRevoking() async throws {
        let clock = MutableClock(1_000_000)
        let store = InMemoryOAuthStore()
        let window = PairingWindow(clock: clock)
        window.hold()
        let server = AuthServer(
            store: store,
            clock: clock,
            onPending: { _ in },
            ids: SystemIds.shared,
            recordInputFailure: { _ in },
            pairing: window,
            pollWaitMs: 0
        )
        let reg = await server.register(metadata: [
            "client_name": .string("Claude"),
            "redirect_uris": .array([.string("https://claude.ai/cb")]),
        ])
        let cid = try #require(reg.body["client_id"]?.stringValue)
        let p = try #require((await server.authorize(
            params: [
                "client_id": cid,
                "redirect_uri": "https://claude.ai/cb",
                "response_type": "code",
                "code_challenge": OAuthCrypto.sha256Base64Url(verifier),
                "code_challenge_method": "S256",
            ],
            clientMetadata: nil,
            issuer: "http://phone.example",
            resource: "http://phone.example/mcp",
            source: .unreported
        )).pendingId)
        server.decide(pendingId: p, approve: true)
        let redir = try #require(await server.poll(pendingId: p).redirect)
        let code = String(redir.split(separator: "code=")[1].split(separator: "&")[0])

        let wrongResource = await server.token(
            form: ["grant_type": "authorization_code", "code": code, "client_id": cid, "code_verifier": verifier],
            basic: nil,
            resource: "https://mcp.example.test/mcp"
        )
        #expect(wrongResource.status == 400)
        #expect(wrongResource.body["error_description"]?.stringValue == TokenErrors.issuedElsewhere)

        let rightResource = await server.token(
            form: ["grant_type": "authorization_code", "code": code, "client_id": cid, "code_verifier": verifier],
            basic: nil,
            resource: "http://phone.example/mcp"
        )
        #expect(rightResource.status == 200)
    }
}
