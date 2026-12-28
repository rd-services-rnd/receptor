import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("PhoneHttpRouter sign-in flow") struct PhoneHttpRouterFlowTests {
    @Test("Register, approve, swap the code with PKCE, then list and call tools on /mcp")
    func fullFlow() async throws {
        let harness = PhoneHttpHarness()
        let registerBody = """
        {"client_name":"Claude","redirect_uris":["\(PhoneHttpHarness.redirect)"],"token_endpoint_auth_method":"client_secret_basic"}
        """
        let registered = try await harness.send("POST", "/register", body: registerBody)
        #expect(registered.status == 201)
        #expect(registered.findHeader("Cache-Control") == "no-store")
        let client = try registered.parseJsonBody()
        let clientId = try #require(client["client_id"]?.stringValue)
        let secret = try #require(client["client_secret"]?.stringValue)

        let challenge = OAuthCrypto.sha256Base64Url(PhoneHttpHarness.verifier)
        let authorizeQuery = PhoneHttpHarness.buildForm([
            ("client_id", clientId),
            ("redirect_uri", PhoneHttpHarness.redirect),
            ("response_type", "code"),
            ("code_challenge", challenge),
            ("code_challenge_method", "S256"),
            ("state", "st-1"),
            ("resource", "\(PhoneHttpHarness.base)/mcp"),
        ])
        let waiting = try await harness.send("GET", "/authorize?\(authorizeQuery)")
        #expect(waiting.status == 200)
        #expect(waiting.findHeader("Content-Type") == PhoneHttpResponse.htmlContentType)
        #expect(waiting.findHeader("X-Frame-Options") == "DENY")
        let pending = try #require(harness.state.listPendings().first)
        #expect(pending.path == .thisPhone)
        let page = waiting.toBodyText()
        #expect(page.contains("Approve on your phone"))
        #expect(page.contains("<b>Claude</b> wants to connect."))
        #expect(page.contains("<p class=\"match\">\(pending.match.answer)</p>"))
        #expect(page.contains("url=/authorize/wait?id=\(AuthServer.formUrlEncode(pending.id))"))

        let stillWaiting = try await harness.send("GET", "/authorize/wait?id=\(AuthServer.formUrlEncode(pending.id))")
        #expect(stillWaiting.status == 200)

        #expect(harness.auth.decide(pendingId: pending.id, approve: true) != nil)
        let done = try await harness.send("GET", "/authorize/wait?id=\(AuthServer.formUrlEncode(pending.id))")
        #expect(done.status == 302)
        let location = try #require(done.findHeader("Location"))
        #expect(location.hasPrefix(PhoneHttpHarness.redirect + "?"))
        let returned = PhoneHttpHarness.parseLocationQuery(location)
        #expect(returned["state"] == "st-1")
        #expect(returned["iss"] == PhoneHttpHarness.base)
        let code = try #require(returned["code"])

        let tokenForm = PhoneHttpHarness.buildForm([
            ("grant_type", "authorization_code"),
            ("code", code),
            ("redirect_uri", PhoneHttpHarness.redirect),
            ("code_verifier", PhoneHttpHarness.verifier),
            ("resource", "\(PhoneHttpHarness.base)/mcp"),
        ])
        let tokens = try await harness.send(
            "POST",
            "/token",
            headers: [
                "Authorization": PhoneHttpHarness.buildBasic(clientId: clientId, secret: secret),
                "Content-Type": "application/x-www-form-urlencoded",
            ],
            body: tokenForm
        )
        #expect(tokens.status == 200)
        #expect(tokens.findHeader("Pragma") == "no-cache")
        let access = try #require(try tokens.parseJsonBody()["access_token"]?.stringValue)

        let listed = try await harness.sendMcp(token: access, [
            "jsonrpc": .string("2.0"), "id": .int(1), "method": .string("tools/list"),
        ])
        #expect(listed.status == 200)
        let tools = try listed.parseJsonBody()["result"]?.objectValue?["tools"]?.arrayValue ?? []
        #expect(tools.compactMap { $0.objectValue?["name"]?.stringValue } == ["exec", "view"])

        let called = try await harness.sendMcp(token: access, [
            "jsonrpc": .string("2.0"),
            "id": .int(2),
            "method": .string("tools/call"),
            "params": .object(["name": .string("exec"), "arguments": .object(["cmd": .string("receptor contacts search Sam")])]),
        ])
        #expect(called.status == 200)
        let result = try #require(try called.parseJsonBody()["result"]?.objectValue)
        #expect(result["content"] == .array([.object(ToolResult.textContent("ran contacts search Sam\n[exit 0, 1.2 s]"))]))
        #expect(result["structuredContent"]?.objectValue?["exit_code"] == .int(0))
        #expect(harness.state.listArgvs() == [["contacts", "search", "Sam"]])

        let viewed = try await harness.sendMcp(token: access, [
            "jsonrpc": .string("2.0"),
            "id": .int(3),
            "method": .string("tools/call"),
            "params": .object(["name": .string("view"), "arguments": .object(["path": .string("/photos/1.jpg")])]),
        ])
        #expect(viewed.status == 200)
        #expect(harness.state.listViewedPaths() == ["/photos/1.jpg"])
    }

    @Test("A declined sign-in sends the app back with access_denied")
    func declined() async throws {
        let harness = PhoneHttpHarness()
        let registered = try await harness.send(
            "POST",
            "/register",
            body: "{\"client_name\":\"Claude\",\"redirect_uris\":[\"\(PhoneHttpHarness.redirect)\"]}"
        )
        let clientId = try #require(try registered.parseJsonBody()["client_id"]?.stringValue)
        let query = PhoneHttpHarness.buildForm([
            ("client_id", clientId),
            ("response_type", "code"),
            ("code_challenge", OAuthCrypto.sha256Base64Url(PhoneHttpHarness.verifier)),
            ("code_challenge_method", "S256"),
        ])
        _ = try await harness.send("GET", "/authorize?\(query)")
        let pending = try #require(harness.state.listPendings().first)
        harness.auth.decide(pendingId: pending.id, approve: false)
        let done = try await harness.send("GET", "/authorize/wait?id=\(AuthServer.formUrlEncode(pending.id))")
        #expect(done.status == 302)
        let returned = PhoneHttpHarness.parseLocationQuery(try #require(done.findHeader("Location")))
        #expect(returned["error"] == "access_denied")
    }

    @Test("Through the hosted link the handler sends the router's answer as gateway frames")
    func gatewayHandler() async throws {
        let harness = PhoneHttpHarness()
        let handler = harness.buildGatewayHandler()
        let frames = PhoneHttpFrameBox()
        let request = GatewayInput.Request(
            id: "0123456789abcdef0123456789abcdef",
            method: "POST",
            path: "/mcp",
            query: [:],
            headers: ["content-type": "application/json"],
            body: .text("{}")
        )
        let exchange = GatewayExchange(request: request) { frame in
            if case .text(let text) = frame {
                frames.append(text)
            }
        }
        try await handler.handle(request: request, phone: .unreadable, exchange: exchange)
        let objects = try frames.list().map { try #require(try JsonValue.parseData(Data($0.utf8)).objectValue) }
        let head = try #require(objects.first)
        #expect(head["status"] == .int(401))
        let headers = head["headers"]?.objectValue ?? [:]
        #expect(headers["www-authenticate"] == .string(
            "Bearer resource_metadata=\"\(PhoneHttpHarness.base)/.well-known/oauth-protected-resource/mcp\""
        ))
        #expect(headers["content-type"] == .string(PhoneHttpResponse.jsonContentType))
        #expect(PhoneHttpGatewayHandler.toGatewayReply(.redirect(location: "https://a.example/cb")) == .redirect(location: "https://a.example/cb"))
        #expect(PhoneHttpGatewayHandler.toGatewayReply(.empty(status: 202)) == .empty(status: 202))
    }
}

final class PhoneHttpFrameBox: @unchecked Sendable {
    private let lock = NSLock()
    private var texts: [String] = []

    func append(_ text: String) { lock.withLock { texts.append(text) } }
    func list() -> [String] { lock.withLock { texts } }
}
