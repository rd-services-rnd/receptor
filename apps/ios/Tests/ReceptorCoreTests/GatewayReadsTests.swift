import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("Gateway reads") struct GatewayReadsTests {
    private static let tablet = DeviceSet.Handle.find("tablet")

    private static func buildCall() throws -> String {
        let body: [String: JsonValue] = [
            "jsonrpc": .string("2.0"),
            "id": .int(1),
            "method": .string("tools/call"),
            "params": .object(["name": .string("exec"), "arguments": .object(["cmd": .string("receptor status")])]),
        ]
        return String(decoding: try JsonValue.object(body).toJsonData(), as: UTF8.self)
    }

    private static func buildHeaders(token: String?, accept: String) -> [String: String] {
        var headers = ["content-type": "application/json", "accept": accept]
        headers["authorization"] = token.map { "Bearer \($0)" }
        return headers
    }

    private static func send(
        _ harness: PhoneHttpHarness,
        sessions: AgentSessions,
        token: String?,
        accept: String = "application/json",
        call: DeviceSet.Call
    ) async throws -> GatewayTestReply {
        try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(sessions: sessions),
            method: "POST",
            path: "/mcp",
            headers: buildHeaders(token: token, accept: accept),
            body: try buildCall(),
            call: call
        )
    }

    @Test("A set call marks the verified agent and reports a read during the call on the final frame")
    func streamedReadIsReported() async throws {
        let harness = PhoneHttpHarness()
        let sessions = AgentSessions(instanceId: "instance")
        let token = try await harness.signIn()
        let principal = try #require(await harness.auth.check(accessToken: token, resource: "\(PhoneHttpHarness.base)/mcp"))
        harness.state.setOnRun { connectionId in
            sessions.mark(connectionId: connectionId, taint: .read(what: "a message", atMs: 0))
        }
        let reply = try await Self.send(
            harness, sessions: sessions, token: token, accept: "text/event-stream", call: .member(source: Self.tablet, proof: nil)
        )
        #expect(reply.status == 200)
        #expect(reply.end["readUntrusted"] == .bool(true))
        #expect(sessions.countLocalReads(connectionId: principal.connectionId) == 1)
        #expect(sessions.findWarning(connectionId: principal.connectionId, clientName: "beta") == "beta recently read a message")
    }

    @Test("A clean JSON reply reports false and ordinary calls omit the field")
    func cleanReplyAndOrdinaryCall() async throws {
        let harness = PhoneHttpHarness()
        let sessions = AgentSessions(instanceId: "instance")
        let token = try await harness.signIn()
        let principal = try #require(await harness.auth.check(accessToken: token, resource: "\(PhoneHttpHarness.base)/mcp"))
        let member = try await Self.send(harness, sessions: sessions, token: token, call: .member(source: Self.tablet, proof: nil))
        #expect(member.end["readUntrusted"] == .bool(false))
        #expect(sessions.findWarning(connectionId: principal.connectionId, clientName: "beta")
            == "beta recently read other people's words on tablet")
        let single = try await Self.send(harness, sessions: sessions, token: token, call: .single)
        #expect(single.end["readUntrusted"] == nil)
    }

    @Test("An unauthenticated request cannot mark a session or store a proof")
    func unauthenticatedCannotMark() async throws {
        let harness = PhoneHttpHarness()
        let sessions = AgentSessions(instanceId: "instance")
        let proof = try #require(DeviceTransfer.Proof.find(String(repeating: "p", count: 64)))
        let reply = try await Self.send(harness, sessions: sessions, token: nil, call: .member(source: Self.tablet, proof: proof))
        #expect(reply.status == 401)
        #expect(reply.end["readUntrusted"] == nil)
        let token = try await harness.signIn()
        let principal = try #require(await harness.auth.check(accessToken: token, resource: "\(PhoneHttpHarness.base)/mcp"))
        #expect(sessions.findTransferProof(connectionId: principal.connectionId) == nil)
        #expect(!sessions.isTainted(connectionId: principal.connectionId))
    }

    @Test("A failed end never carries the read report")
    func failedEndOmitsReport() async throws {
        let frames = PhoneHttpFrameBox()
        let request = GatewayInput.Request(
            id: PhoneHttpHarness.requestId, method: "POST", path: "/mcp", query: [:], headers: [:], body: .text(""),
            call: .member(source: Self.tablet, proof: nil)
        )
        let exchange = GatewayExchange(request: request) { frame in
            if case .text(let text) = frame {
                frames.append(text)
            }
        }
        let principal = Principal(connectionId: "c", clientId: "id", clientName: "beta", grant: "g", execMode: .receptor)
        await exchange.beginDeviceCall(principal: principal, sessions: AgentSessions(instanceId: "instance"))
        await #expect(throws: GatewayReadsTestError.self) {
            try await exchange.respondEventStream { _ in throw GatewayReadsTestError.cut }
        }
        try await exchange.respondFailed()
        let last = try #require(frames.list().last)
        let end = try #require(try JsonValue.parseData(Data(last.utf8)).objectValue)
        #expect(end["failed"] == .bool(true))
        #expect(end["readUntrusted"] == nil)
    }
}

private enum GatewayReadsTestError: Error {
    case cut
}
