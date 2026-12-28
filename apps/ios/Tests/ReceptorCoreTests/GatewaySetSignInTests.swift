import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("Gateway set sign-in") struct GatewaySetSignInTests {
    private static let nonce = "0123456789abcdef0123456789abcdef"

    private static func register(_ harness: PhoneHttpHarness) async throws -> String {
        let registered = try await harness.send(
            "POST",
            "/register",
            body: "{\"client_name\":\"Claude\",\"redirect_uris\":[\"\(PhoneHttpHarness.redirect)\"]}"
        )
        return try #require(try registered.parseJsonBody()["client_id"]?.stringValue)
    }

    private static func authorize(
        _ harness: PhoneHttpHarness,
        resource: String = PhoneHttpHarness.base + "/mcp",
        clientId: String? = nil, named: Bool = true
    ) async throws -> GatewayTestReply {
        let clientId = if let clientId { clientId } else { try await register(harness) }
        return try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(),
            method: "GET",
            path: "/authorize",
            query: [
                "client_id": clientId,
                "redirect_uri": PhoneHttpHarness.redirect,
                "response_type": "code",
                "code_challenge": OAuthCrypto.sha256Base64Url(PhoneHttpHarness.verifier),
                "code_challenge_method": "S256",
                "state": nonce,
                "resource": resource,
            ],
            headers: named ? ["x-receptor-approval": #"{"id":"\#(nonce)","name":"Phone","ttlMs":180000}"#] : [:]
        )
    }

    @Test func theRelaysRequestForTheGatewayAddressAsksTheOwner() async throws {
        let harness = PhoneHttpHarness()
        let reply = try await Self.authorize(harness, resource: PhoneHttpHarness.base + "/mcp")
        #expect(reply.status == 200)
        #expect(harness.state.listPendings().count == 1)
    }

    @Test func aRequestForAnotherAddressAsksNothing() async throws {
        let harness = PhoneHttpHarness()
        let reply = try await Self.authorize(harness, resource: "https://p1.example.net/mcp")
        #expect(reply.status != 200)
        #expect(harness.state.listPendings().isEmpty)
    }

    @Test func aClientNamedByItsMetadataAddressAsksTheOwner() async throws {
        let harness = PhoneHttpHarness(metadata: ClientMetadataFetchTests.build())
        let reply = try await Self.authorize(harness, clientId: ClientMetadataFetchTests.clientId)
        #expect(reply.status == 200)
        #expect(harness.state.listPendings().map(\.clientName) == ["Claude"])
    }

    @Test func aClosedPairingWindowAnswersWithoutFetchingTheMetadata() async throws {
        let log = MetadataFetchLog()
        let harness = PhoneHttpHarness(metadata: ClientMetadataFetchTests.build(log: log), isPairingOpen: false)
        let reply = try await Self.authorize(harness, clientId: ClientMetadataFetchTests.clientId, named: false)
        #expect(reply.headers["x-receptor-refusal"] == .string("pairing_closed"))
        #expect(reply.body.contains("Connect an agent"))
        #expect(log.listDownloads().isEmpty)
        #expect(harness.state.listPendings().isEmpty)
    }

    @Test func metadataThatCannotBeFetchedLeavesTheAppNotSetUp() async throws {
        let harness = PhoneHttpHarness(metadata: ClientMetadataFetchTests.build(addresses: [[127, 0, 0, 1]]))
        let reply = try await Self.authorize(harness, clientId: ClientMetadataFetchTests.clientId)
        #expect(reply.status == 400)
        #expect(reply.headers["x-receptor-refusal"] == .string("client_unreadable"))
        #expect(reply.body.contains("set up to connect"))
        #expect(harness.state.listPendings().isEmpty)
    }
}
