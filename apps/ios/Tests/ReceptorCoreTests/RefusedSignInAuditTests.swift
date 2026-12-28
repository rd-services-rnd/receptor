import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private struct SignedInApp {
    let clientId: String
    let accessToken: String
    let refreshToken: String
}

private extension PhoneHttpHarness {
    static let moreThanAMinuteOfRows = 50

    func registerApp(named name: String) async throws -> String {
        let registered = try await send(
            "POST",
            "/register",
            body: "{\"client_name\":\"\(name)\",\"redirect_uris\":[\"\(Self.redirect)\"]}"
        )
        return try #require(try registered.parseJsonBody()["client_id"]?.stringValue)
    }

    func approveCode(clientId: String) async throws -> String {
        let query = Self.buildForm([
            ("client_id", clientId),
            ("response_type", "code"),
            ("code_challenge", OAuthCrypto.sha256Base64Url(Self.verifier)),
            ("code_challenge_method", "S256"),
        ])
        _ = try await send("GET", "/authorize?\(query)")
        let pending = try #require(state.listPendings().last)
        #expect(auth.decide(pendingId: pending.id, approve: true) != nil)
        let done = try await send("GET", "/authorize/wait?id=\(AuthServer.formUrlEncode(pending.id))")
        let location = try #require(done.findHeader("Location"))
        return try #require(Self.parseLocationQuery(location)["code"])
    }

    func signIn(named name: String) async throws -> SignedInApp {
        let clientId = try await registerApp(named: name)
        let code = try await approveCode(clientId: clientId)
        let tokens = try await sendToken([
            ("grant_type", "authorization_code"),
            ("client_id", clientId),
            ("code", code),
            ("code_verifier", Self.verifier),
        ])
        let body = try tokens.parseJsonBody()
        return SignedInApp(
            clientId: clientId,
            accessToken: try #require(body["access_token"]?.stringValue),
            refreshToken: try #require(body["refresh_token"]?.stringValue)
        )
    }

    @discardableResult
    func sendToken(_ fields: [(String, String)]) async throws -> PhoneHttpResponse {
        try await send("POST", "/token", body: Self.buildForm(fields))
    }

    func renew(clientId: String, refreshToken: String) async throws -> PhoneHttpResponse {
        try await sendToken([("grant_type", "refresh_token"), ("client_id", clientId), ("refresh_token", refreshToken)])
    }

    func sendUnknownClientRefusals() async throws {
        for index in 0..<Self.moreThanAMinuteOfRows {
            let reply = try await sendToken([("grant_type", "made-up-grant-\(index)"), ("client_id", "made-up-client-\(index)")])
            #expect(reply.status == 401)
        }
    }

    func listAuditLines(_ action: OAuthAuditAction) -> [String] {
        state.listAuditLines().filter { $0.hasPrefix(action.key + " ") }
    }
}

@Suite("Refused sign-ins in Activity") struct RefusedSignInAuditTests {
    private let perMinute = AuthServer.tokenRefusalsRecordedPerMinute

    @Test("Refusals of unknown clients are recorded a few times a minute, in fixed words")
    func unknownClientsAreLimitedAndNeverQuoted() async throws {
        let harness = PhoneHttpHarness()
        try await harness.sendUnknownClientRefusals()

        let expected = "signin.token failed unknown client: ? refused: Unknown client"
        #expect(harness.listAuditLines(.signInToken) == Array(repeating: expected, count: perMinute))

        harness.state.advance(by: 60_000)
        try await harness.sendUnknownClientRefusals()
        #expect(harness.listAuditLines(.signInToken).count == perMinute * 2)
    }

    @Test("An app the owner never approved is recorded as an unknown client")
    func unapprovedAppIsAnUnknownClient() async throws {
        let harness = PhoneHttpHarness()
        let clientId = try await harness.registerApp(named: "Words of its own")
        for _ in 0..<PhoneHttpHarness.moreThanAMinuteOfRows {
            #expect(try await harness.renew(clientId: clientId, refreshToken: "none").status == 400)
        }
        let expected = "signin.token failed unknown client: refresh_token refused: Refresh token is invalid"
        #expect(harness.listAuditLines(.signInToken) == Array(repeating: expected, count: perMinute))
    }

    @Test("A known app's refusal is recorded after many refusals of unknown clients")
    func knownAppStaysVisible() async throws {
        let harness = PhoneHttpHarness()
        let app = try await harness.signIn(named: "Claude")
        try await harness.sendUnknownClientRefusals()

        #expect(try await harness.renew(clientId: app.clientId, refreshToken: "none").status == 400)
        #expect(harness.listAuditLines(.signInToken).last
            == "signin.token failed Claude: refresh_token refused: Refresh token is invalid")
    }

    @Test("A known app's own refusals are limited and leave another app's visible")
    func eachKnownAppHasItsOwnLimit() async throws {
        let harness = PhoneHttpHarness()
        let first = try await harness.signIn(named: "Claude")
        let second = try await harness.signIn(named: "Cursor")
        for _ in 0..<PhoneHttpHarness.moreThanAMinuteOfRows {
            try await harness.sendToken([("grant_type", "words of its own"), ("client_id", first.clientId)])
        }
        let firstLines = harness.listAuditLines(.signInToken).filter { $0.contains("Claude") && $0.contains("refused") }
        let expected = "signin.token failed Claude: ? refused: Use authorization_code or refresh_token"
        #expect(firstLines == Array(repeating: expected, count: perMinute))

        _ = try await harness.renew(clientId: second.clientId, refreshToken: "none")
        #expect(harness.listAuditLines(.signInToken).last
            == "signin.token failed Cursor: refresh_token refused: Refresh token is invalid")
    }

    @Test("A refusal that ends a sign-in is always recorded")
    func endedSignInIsAlwaysRecorded() async throws {
        let harness = PhoneHttpHarness()
        let app = try await harness.signIn(named: "Claude")
        let renewed = try await harness.renew(clientId: app.clientId, refreshToken: app.refreshToken)
        let next = try #require(try renewed.parseJsonBody()["refresh_token"]?.stringValue)
        #expect(try await harness.renew(clientId: app.clientId, refreshToken: next).status == 200)
        for _ in 0..<PhoneHttpHarness.moreThanAMinuteOfRows {
            _ = try await harness.renew(clientId: app.clientId, refreshToken: "none")
        }

        #expect(try await harness.renew(clientId: app.clientId, refreshToken: app.refreshToken).status == 400)
        #expect(harness.auth.listConnections().isEmpty)
        #expect(harness.listAuditLines(.signInToken).last
            == "signin.token failed Claude: refresh_token refused: \(TokenErrors.refreshReused)")
    }

    @Test("Every finished sign-in is recorded, whatever was refused before it")
    func finishedSignInsAreAlwaysRecorded() async throws {
        let harness = PhoneHttpHarness()
        let names = (0..<(perMinute + 2)).map { "App \($0)" }
        for name in names {
            try await harness.sendUnknownClientRefusals()
            _ = try await harness.signIn(named: name)
        }
        let finished = harness.listAuditLines(.signInToken).filter { $0.hasPrefix("signin.token ok ") }
        #expect(finished == names.map { "signin.token ok \($0): sign-in finished" })
    }

    @Test("A known app's token used at another address is recorded after many unknown tokens")
    func otherAddressStaysVisible() async throws {
        let harness = PhoneHttpHarness()
        let app = try await harness.signIn(named: "Claude")
        for index in 0..<PhoneHttpHarness.moreThanAMinuteOfRows {
            let reply = try await harness.sendMcp(token: "made-up-\(index)", ["jsonrpc": .string("2.0")])
            #expect(reply.status == 401)
        }
        #expect(harness.listAuditLines(.tokenRefused).count == perMinute)

        let request = PhoneHttpRequest(method: "POST", path: "/mcp", headers: ["Authorization": "Bearer \(app.accessToken)"])
        for _ in 0..<PhoneHttpHarness.moreThanAMinuteOfRows {
            #expect(await harness.router.handle(request, base: "https://other.example").status == 401)
        }
        let expected = "token.refused other_address Claude"
        #expect(harness.listAuditLines(.tokenRefused).filter { $0 == expected }.count == perMinute)
    }
}
