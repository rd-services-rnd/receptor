import Foundation
import Testing
@testable import ReceptorCore

@Suite("Where a sign-in may return") struct RedirectAddressTests {
    private static let combiningMark = "\u{301}"
    private static let otherSite = "http://evil.example/\(combiningMark)@localhost/callback"

    private static func register(_ harness: PhoneHttpHarness, redirect: String) async throws -> PhoneHttpResponse {
        let body = try JsonValue.object(["redirect_uris": .array([.string(redirect)])]).toJsonData()
        return try await harness.send("POST", "/register", body: String(decoding: body, as: UTF8.self))
    }

    private static func authorize(_ harness: PhoneHttpHarness, clientId: String, redirect: String) async throws -> PhoneHttpResponse {
        let query = PhoneHttpHarness.buildForm([
            ("client_id", clientId),
            ("redirect_uri", redirect),
            ("response_type", "code"),
            ("code_challenge", OAuthCrypto.sha256Base64Url(PhoneHttpHarness.verifier)),
            ("code_challenge_method", "S256"),
        ])
        return try await harness.send("GET", "/authorize?\(query)")
    }

    private static func isAllowed(_ address: String) -> Bool {
        OAuthUriInput.parse(address, recordInputFailure: { _ in }).isRedirectAllowed
    }

    @Test("A sign-in never returns to another site whose address only looks like this device", arguments: [
        otherSite,
        "http://evil.example?\(combiningMark)@localhost/callback",
        "http://evil.example#\(combiningMark)@localhost/callback",
        "http://evil.example@localhost/callback",
        "http://localhost@evil.example/callback",
        "http://localhost\(combiningMark)/callback",
        "http://localhost/callback\(combiningMark)",
        "http://evil.example\\@localhost/callback",
        "http://localhost/call back",
        "http://localhost/callback\n",
    ])
    func addressOfAnotherSite(address: String) async throws {
        let harness = PhoneHttpHarness()
        let registered = try await Self.register(harness, redirect: "http://localhost/callback")
        let clientId = try #require(try registered.parseJsonBody()["client_id"]?.stringValue)

        let response = try await Self.authorize(harness, clientId: clientId, redirect: address)
        #expect(response.status == 400)
        #expect(harness.state.listPendings().isEmpty)
        #expect(try await Self.register(harness, redirect: address).status == 400)
    }

    @Test("An address with a sign-in name or characters outside ASCII can't be registered", arguments: [
        otherSite,
        "https://user@client.example/cb",
        "https://user:word@client.example/cb",
        "https://@client.example/cb",
        "https://client.example/caf\u{e9}",
        "https://client.example/\u{212A}",
        "com.example://user@host/cb",
        "https://client.example/\u{7f}",
    ])
    func addressesThatAreRefused(address: String) async throws {
        #expect(!Self.isAllowed(address))
        #expect(try await Self.register(PhoneHttpHarness(), redirect: address).status == 400)
    }

    @Test("Return addresses that apps really use still work", arguments: [
        ("http://localhost/callback", "http://localhost:51234/callback"),
        ("http://127.0.0.1:80/callback", "http://127.0.0.1:6274/callback"),
        ("http://[::1]/callback", "http://[::1]:49152/callback"),
        ("https://claude.ai/api/mcp/auth_callback", "https://claude.ai/api/mcp/auth_callback"),
        ("https://client.example:8443/cb?next=%2Fhome", "https://client.example:8443/cb?next=%2Fhome"),
        ("https://client.example/cb/@me", "https://client.example/cb/@me"),
        ("com.example.app://oauth/callback", "com.example.app://oauth/callback"),
        ("com.example.app:/callback", "com.example.app:/callback"),
    ])
    func realAddresses(registered: String, requested: String) async throws {
        let harness = PhoneHttpHarness()
        let reply = try await Self.register(harness, redirect: registered)
        #expect(reply.status == 201)
        let clientId = try #require(try reply.parseJsonBody()["client_id"]?.stringValue)
        #expect(try await Self.authorize(harness, clientId: clientId, redirect: requested).status == 200)
        #expect(harness.state.listPendings().map(\.redirectUri) == [requested])
    }

    @Test("A return address stored before this check is refused when it is used")
    func addressStoredEarlier() async throws {
        let store = InMemoryOAuthStore()
        store.saveClient(OAuthClient(clientId: "old", clientName: "Old", redirectUris: [Self.otherSite], createdAt: 1))
        let window = PairingWindow(clock: SystemClock())
        window.hold()
        let server = AuthServer(
            store: store, clock: SystemClock(), onPending: { _ in }, ids: SystemIds.shared,
            recordInputFailure: { _ in }, pairing: window, pollWaitMs: 0
        )
        for asked in [["client_id": "old"], ["client_id": "old", "redirect_uri": Self.otherSite]] {
            let reply = await server.authorize(
                params: asked, clientMetadata: nil, issuer: "i", resource: "r", source: .unreported
            )
            #expect(reply == AuthServer.pageError(AuthServer.returnAddressChanged))
        }
    }

    @Test("An app isn't named after a site that its own address doesn't point to")
    func metadataAddressName() {
        let redirects = JsonValue.array([.string("https://client.example/cb")])
        func find(_ id: String) -> ClientReference {
            ClientReference.parse(
                clientId: id, metadata: ["client_id": .string(id), "redirect_uris": redirects], recordInputFailure: { _ in }
            )
        }
        #expect(find("https://evil.example/\(Self.combiningMark)@claude.ai/app") == .unknown)
        #expect(find("https://claude.ai@evil.example/app") == .unknown)
        #expect(find("https://client.example/app")
            == .metadata(id: "https://client.example/app", name: "client.example", redirectUris: ["https://client.example/cb"]))
    }

    @Test("A folder for a fetched file never steps up, whatever follows the step", arguments: [
        "out/../\(combiningMark)x", "..", "../x", "a/../\(combiningMark)", "/\(combiningMark)x", "/x", "~/../\(combiningMark)x",
    ])
    func fetchFolderStepsUp(folder: String) {
        #expect(throws: CommandFailure.self) { try FilesFetchInput.parseFolder(folder) }
    }

    @Test("Ordinary folder names for a fetched file still work")
    func fetchFolders() throws {
        #expect(try FilesFetchInput.parseFolder("~/out/caf\u{e9}/./b") == "out/caf\u{e9}/b")
        #expect(try FilesFetchInput.parseFolder("cafe\(Self.combiningMark)/b") == "out/cafe\(Self.combiningMark)/b")
        #expect(try FilesFetchInput.parseFolder("...") == "out/...")
    }
}
