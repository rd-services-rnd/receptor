import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("PhoneHttpRouter routes") struct PhoneHttpRouterRoutesTests {
    private let base = PhoneHttpHarness.base

    @Test("Protected resource metadata is served at both addresses", arguments: [
        "/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/mcp",
    ])
    func protectedResource(path: String) async throws {
        let response = try await PhoneHttpHarness().send("GET", path)
        #expect(response.status == 200)
        #expect(try response.parseJsonBody() == [
            "resource": .string("\(base)/mcp"),
            "authorization_servers": .array([.string(base)]),
            "bearer_methods_supported": .array([.string("header")]),
            "resource_name": .string("Receptor"),
        ])
    }

    @Test("Authorisation server metadata is served at all three addresses", arguments: [
        "/.well-known/oauth-authorization-server",
        "/.well-known/oauth-authorization-server/mcp",
        "/.well-known/openid-configuration",
    ])
    func authorizationServer(path: String) async throws {
        let body = try await PhoneHttpHarness().send("GET", path).parseJsonBody()
        #expect(body["issuer"] == .string(base))
        #expect(body["authorization_endpoint"] == .string("\(base)/authorize"))
        #expect(body["token_endpoint"] == .string("\(base)/token"))
        #expect(body["registration_endpoint"] == .string("\(base)/register"))
        #expect(body["code_challenge_methods_supported"] == .array([.string("S256")]))
        #expect(body["token_endpoint_auth_methods_supported"] == .array(
            [.string("none"), .string("client_secret_post"), .string("client_secret_basic")]
        ))
        #expect(body["client_id_metadata_document_supported"] == .bool(true))
        #expect(body["authorization_response_iss_parameter_supported"] == .bool(true))
    }

    @Test("/mcp without a token is refused with a challenge that names the metadata")
    func mcpWithoutToken() async throws {
        let response = try await PhoneHttpHarness().send("POST", "/mcp", body: "{}")
        #expect(response.status == 401)
        #expect(response.findHeader("www-authenticate") == "Bearer resource_metadata=\"\(base)/.well-known/oauth-protected-resource/mcp\"")
        #expect(try response.parseJsonBody()["error"] == .string("unauthorized"))
    }

    @Test("/mcp with an unknown token says the token is invalid")
    func mcpWithBadToken() async throws {
        let response = try await PhoneHttpHarness().send("POST", "/mcp", headers: ["authorization": "bearer nope"], body: "{}")
        #expect(response.status == 401)
        #expect(response.findHeader("WWW-Authenticate") == "Bearer resource_metadata=\"\(base)/.well-known/oauth-protected-resource/mcp\", error=\"invalid_token\"")
        #expect(try response.parseJsonBody()["error"] == .string("invalid_token"))
    }

    @Test("/mcp with a token while Receptor is paused asks the app to retry later")
    func mcpWhilePaused() async throws {
        let harness = PhoneHttpHarness()
        harness.state.setGate("Paused")
        let response = try await harness.send("POST", "/mcp", headers: ["Authorization": "Bearer abc"], body: "{}")
        #expect(response.status == 503)
        #expect(response.findHeader("Retry-After") == "60")
        #expect(try response.parseJsonBody()["error"] == .string("temporarily_unavailable"))
    }

    @Test("Opening /mcp in a browser says it is for the AI app", arguments: ["GET", "DELETE"])
    func mcpInBrowser(method: String) async throws {
        let response = try await PhoneHttpHarness().send(method, "/mcp")
        #expect(response.status == 405)
        #expect(response.findHeader("Allow") == "POST")
        #expect(response.toBodyText() == PhoneHttpRouter.mcpInBrowserText)
    }

    @Test("The home page names the address to add")
    func home() async throws {
        let response = try await PhoneHttpHarness().send("GET", "/")
        #expect(response.toBodyText() == "This is Receptor on your phone.\nTo connect an app, add this address to it:\n\(base)/mcp\n")
    }

    @Test("Unknown paths and wrong methods get 404", arguments: [
        ("GET", "/nothing"), ("POST", "/authorize"), ("GET", "/token"), ("GET", "/register"), ("GET", "/activity"),
    ])
    func notFound(method: String, path: String) async throws {
        let response = try await PhoneHttpHarness().send(method, path)
        #expect(response.status == 404)
        #expect(response.toBodyText() == GatewayHttpReplyConstants.notFoundText)
    }

    @Test("Health answers with the phone's JSON and refuses a query")
    func health() async throws {
        let harness = PhoneHttpHarness(health: ["connections": .array([.object(["id": .string("c1")])])])
        let response = try await harness.send("GET", "/health")
        #expect(response.status == 200)
        #expect(response.findHeader("Cache-Control") == "no-store")
        #expect(try response.parseJsonBody()["connections"] == .array([.object(["id": .string("c1")])]))
        let refused = try await harness.send("GET", "/health?x=1")
        #expect(refused.status == 400)
        #expect(refused.toBodyText() == PhoneHttpRouter.healthTakesNoQueryText)
        #expect(harness.state.listFailures() == ["Invalid connection health request"])
    }

    @Test("Registering without a JSON object is refused")
    func registerNotJson() async throws {
        let response = try await PhoneHttpHarness().send("POST", "/register", body: "[1]")
        #expect(response.status == 400)
        #expect(try response.parseJsonBody()["error"] == .string("invalid_client_metadata"))
    }

    @Test("Oversized bodies are refused before they are read", arguments: ["/register", "/token"])
    func tooLarge(path: String) async throws {
        let body = String(repeating: "a", count: Int(GatewayBodyLimit.token.maxBytes) + 1)
        let response = try await PhoneHttpHarness().send("POST", path, body: body)
        #expect(response.status == 413)
    }

    @Test("A token request without a client is refused as invalid_client")
    func tokenWithoutClient() async throws {
        let response = try await PhoneHttpHarness().send("POST", "/token", body: "grant_type=authorization_code")
        #expect(response.status == 401)
        #expect(try response.parseJsonBody()["error"] == .string("invalid_client"))
    }

    @Test("A token form that is not valid percent-encoding is refused")
    func tokenBadForm() async throws {
        let response = try await PhoneHttpHarness().send("POST", "/token", body: "code=%zz")
        #expect(response.status == 400)
        #expect(try response.parseJsonBody()["error"] == .string("invalid_request"))
    }

    @Test("Waiting without an id shows the incomplete-link page")
    func waitWithoutId() async throws {
        let response = try await PhoneHttpHarness().send("GET", "/authorize/wait")
        #expect(response.status == 400)
        #expect(response.toBodyText().contains(PhoneHttpPage.escape(AuthServer.incompleteLink)))
    }

    @Test("Authorising an unknown client shows the cannot-connect page")
    func authorizeWithUnknownClient() async throws {
        let response = try await PhoneHttpHarness().send("GET", "/authorize?client_id=rc_unknown&response_type=code")
        #expect(response.status == 400)
        #expect(response.toBodyText().contains("Can&#39;t connect"))
    }

    @Test("Request targets are split into path and query, and bad ones are refused")
    func parseTarget() throws {
        let request = try PhoneHttpRequest.parse(
            method: "get", target: "/authorize/wait?id=a%2Bb&x=1+2", headers: ["X-A": "1"], body: Data(), source: .unreported
        )
        #expect(request.method == "GET")
        #expect(request.path == "/authorize/wait")
        #expect(request.query == ["id": "a+b", "x": "1 2"])
        #expect(request.findHeader("x-a") == "1")
        #expect(throws: PhoneHttpRequestError.invalidTarget) {
            try PhoneHttpRequest.parse(method: "GET", target: "mcp", headers: [:], body: Data(), source: .unreported)
        }
        #expect(throws: PhoneHttpRequestError.invalidQuery) {
            try PhoneHttpRequest.parse(method: "GET", target: "/a?b=%z", headers: [:], body: Data(), source: .unreported)
        }
    }
}
