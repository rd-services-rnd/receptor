import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite struct NamedApprovalTests {
    private let nonce = String(repeating: "ab", count: 16)
    private let header = "x-receptor-approval"
    private let harness = PhoneHttpHarness(metadata: ClientMetadataFetchTests.build(), isPairingOpen: false)

    private var query: [String: String] {
        [
            "client_id": ClientMetadataFetchTests.clientId,
            "redirect_uri": PhoneHttpHarness.redirect,
            "response_type": "code",
            "code_challenge": OAuthCrypto.sha256Base64Url(PhoneHttpHarness.verifier),
            "code_challenge_method": "S256",
            "state": nonce
        ]
    }

    private func notice(_ ttl: Int64 = 100_000) -> String {
        #"{"id":"\#(nonce)","name":"Pixel","ttlMs":\#(ttl),"connectionRef":"abcd"}"#
    }

    private func request(_ value: String?) async throws -> GatewayTestReply {
        try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(), method: "GET", path: "/authorize",
            query: query, headers: value.map { [header: $0] } ?? [:]
        )
    }

    private func exchange(_ pending: PendingAuthorization) async throws -> GatewayTestReply {
        let redirect = await harness.auth.poll(pendingId: pending.id)
        let fields = PhoneHttpHarness.parseLocationQuery(try #require(redirect.redirect))
        let form = PhoneHttpHarness.buildForm([
            ("grant_type", "authorization_code"), ("code", try #require(fields["code"])),
            ("client_id", pending.clientId), ("redirect_uri", pending.redirectUri),
            ("code_verifier", PhoneHttpHarness.verifier)
        ])
        return try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(), method: "POST", path: "/token",
            headers: [DeviceSet.supportHeader: DeviceSet.version], body: form
        )
    }

    @Test func receiptIsStableAndOnlyThisRequestCanPair() async throws {
        let reply = try await request(notice())
        #expect(reply.status == 200)
        let pending = try #require(harness.state.listPendings().first)
        #expect(pending.clientName == "Claude")
        #expect(pending.id.range(of: "^[A-Za-z0-9_-]{1,128}$", options: .regularExpression) != nil)
        #expect(reply.body.contains("/authorize/wait?id=\(pending.id)\""))
        #expect(reply.body.contains(pending.match.answer))
        #expect(try await request(nil).status == 400)
        #expect(try await request(notice()).status == 400)
        #expect(await harness.auth.poll(pendingId: pending.id).pendingId == pending.id)
        harness.auth.decide(pendingId: pending.id, approve: false)
        let denied = await harness.auth.poll(pendingId: pending.id)
        let fields = PhoneHttpHarness.parseLocationQuery(try #require(denied.redirect))
        #expect(fields["error"] == "access_denied")
        #expect(fields["state"] == nonce)
        #expect(fields["iss"] == PhoneHttpHarness.base)
        #expect(try await request(notice()).status == 400)
        #expect(harness.state.listPendings().count == 1)
    }

    @Test func directAndMalformedRequestsNeverPrompt() async throws {
        let target = "/authorize?" + PhoneHttpHarness.buildForm(query.map { ($0.key, $0.value) })
        #expect(try await harness.send("GET", target, headers: [header: notice()]).status == 400)
        let open = PhoneHttpHarness(metadata: ClientMetadataFetchTests.build())
        #expect(try await open.send("GET", target, headers: [header: notice()]).status == 400)
        #expect(open.state.listPendings().isEmpty)
        let mismatch = notice().replacingOccurrences(of: nonce, with: String(repeating: "a", count: 32))
        for value in ["{}", mismatch, notice(0), notice(180_001), notice().replacingOccurrences(of: "abcd", with: "!"), notice().replacingOccurrences(of: nonce, with: nonce.uppercased())] {
            #expect(try await request(value).status == 400)
        }
        #expect(harness.state.listPendings().isEmpty)
    }
}

extension NamedApprovalTests {
    @Test func sleepingPastTheDeadlineCannotCreateAConnection() async throws {
        _ = try await request(notice())
        let pending = try #require(harness.state.listPendings().first)
        #expect(pending.phoneName == "Pixel")
        #expect(pending.deadlineMs == 1_100_000)
        harness.state.advance(by: 100_000)
        #expect(harness.auth.decide(pendingId: pending.id, approve: true) == nil)
        let reply = await harness.auth.poll(pendingId: pending.id)
        #expect(reply.redirect?.contains("access_denied") == true)
        #expect(try await request(notice(180_001)).status == 400)
    }

    @Test func theMatchingVerifierRedeemsTheCode() async throws {
        _ = try await request(notice())
        let pending = try #require(harness.state.listPendings().first)
        #expect(harness.auth.decide(pendingId: pending.id, approve: true) != nil)
        let redirect = await harness.auth.poll(pendingId: pending.id)
        let fields = PhoneHttpHarness.parseLocationQuery(try #require(redirect.redirect))
        let code = try #require(fields["code"])
        #expect(fields["state"] == nonce)
        #expect(fields["iss"] == PhoneHttpHarness.base)
        let token = await harness.auth.token(form: [
            "grant_type": "authorization_code", "code": code, "client_id": pending.clientId,
            "redirect_uri": pending.redirectUri, "code_verifier": PhoneHttpHarness.verifier
        ], basic: nil, resource: PhoneHttpHarness.base + "/mcp")
        #expect(token.status == 200)
        #expect(token.body["access_token"] != nil)
    }

    @Test func theSocketRetainsOneApprovalHeader() throws {
        let frame = #"{"t":"req","id":"\#(nonce)","method":"GET","path":"/authorize","body":"","headers":{"x-receptor-approval":"notice"}}"#
        guard case .request(let input) = GatewayInput.parse(text: frame, recordFailure: { _ in }) else {
            Issue.record("Missing gateway request")
            return
        }
        #expect(input.headers[header] == "notice")
        let duplicate = frame.replacingOccurrences(of: #""notice""#, with: #""notice","X-Receptor-Approval":"again""#)
        #expect(GatewayInput.parse(text: duplicate, recordFailure: { _ in }) == .invalid)
    }
}

extension NamedApprovalTests {
    @Test func aDecisionCannotBeReplayedAfterTheCodeTimesOut() async throws {
        let value = notice(180_000)
        _ = try await request(value)
        let pending = try #require(harness.state.listPendings().first)
        harness.auth.decide(pendingId: pending.id, approve: false)
        harness.state.advance(by: AuthServer.codeTtlMs + 1)
        _ = await harness.auth.poll(pendingId: pending.id)
        #expect(try await request(value).status == 400)
        #expect(harness.state.listPendings().count == 1)
    }

    @Test func anotherRequestCannotReplaceTheOneOnScreen() async throws {
        _ = try await request(notice())
        let other = String(repeating: "c", count: 32)
        var params = query
        params["state"] = other
        let reply = try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(), method: "GET", path: "/authorize", query: params,
            headers: [header: notice().replacingOccurrences(of: nonce, with: other)]
        )
        #expect(reply.status == 429)
        #expect(harness.state.listPendings().count == 1)
    }
}

extension NamedApprovalTests {
    @Test func onlyTheCurrentHostedGrantCanBeSignedOut() async throws {
        let open = PhoneHttpHarness(metadata: ClientMetadataFetchTests.build())
        let missing = try await PhoneHttpHarness.sendThroughGateway(
            open.buildGatewayHandler(), method: "GET", path: "/authorize", query: query
        )
        #expect(missing.headers["x-receptor-refusal"] == .string("pairing_closed"))
        #expect(try await request(notice(0)).headers["x-receptor-refusal"] == .string("approval_expired"))
        harness.state.setGate("Paused")
        #expect(try await request(notice()).headers["x-receptor-refusal"] == .string("paused"))
        harness.state.setGate(nil)
        _ = try await request(notice())
        let pending = try #require(harness.state.listPendings().first)
        let connection = try #require(harness.auth.decide(pendingId: pending.id, approve: true))
        let token = try await exchange(pending)
        let body = try #require(try JsonValue.parseData(Data(token.body.utf8)).objectValue)
        let ref = String(OAuthCrypto.sha256Hex(connection.grant).prefix(32))
        #expect(body["connection_ref"] == .string(ref))
        let action = try RemoteNarrowing.parse(kind: "sign_out", ref: ref)
        #expect(action.toRefText() == ref)
        #expect(action.auditAction.key == "signin.ended")
        #expect(throws: RemoteValidationError.self) { try RemoteNarrowing.parse(kind: "sign_out", ref: nil) }
        #expect(try harness.auth.signOut(ConnectionRef.parse(connection.id)) == nil)
        #expect(harness.auth.isSignedIn(connectionId: connection.id))
        let current = try ConnectionRef.parse(ref)
        #expect(harness.auth.signOut(current)?.id == connection.id)
        #expect(!harness.auth.isSignedIn(connectionId: connection.id))
        #expect(harness.auth.findConnection(id: connection.id) != nil)
        #expect(harness.auth.signOut(current) == nil)
    }
}

extension NamedApprovalTests {
    @Test func replacementKeepsTheAgentButRejectsAnOldGrantEnding() async throws {
        _ = try await request(notice())
        let first = try #require(harness.state.listPendings().first)
        let old = try #require(harness.auth.decide(pendingId: first.id, approve: true))
        let oldRef = try #require(old.hostedRef)
        let next = String(repeating: "c", count: 32)
        var params = query
        params["state"] = next
        let value = notice().replacingOccurrences(of: nonce, with: next).replacingOccurrences(of: "abcd", with: oldRef.value)
        let receipt = try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(), method: "GET", path: "/authorize", query: params, headers: [header: value]
        )
        #expect(receipt.status == 200)
        let second = try #require(harness.state.listPendings().last)
        let current = try #require(harness.auth.decide(pendingId: second.id, approve: true))
        #expect(current.id == old.id)
        #expect(current.hostedRef != oldRef)
        #expect(try await exchange(second).status == 200)
        #expect(harness.auth.signOut(oldRef) == nil)
        #expect(harness.auth.isSignedIn(connectionId: current.id))
        #expect(harness.auth.revoke(connectionId: current.id) == current.hostedRef)
    }
}
