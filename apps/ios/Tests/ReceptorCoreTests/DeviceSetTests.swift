import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("Device sets") struct DeviceSetTests {
    private static let id = String(repeating: "1", count: 32)
    private static let support = "\"x-receptor-device-sets\":\"1\""
    private static let proof = String(repeating: "p", count: 64)

    private static func parse(headers: String, bodyBytes: Int? = nil) -> GatewayInput {
        let sized = bodyBytes.map { ",\"bodyBytes\":\($0)" } ?? ""
        let text = "{\"t\":\"req\",\"id\":\"\(id)\",\"method\":\"POST\",\"path\":\"/mcp\",\"body\":\"\",\"headers\":{\(headers)}\(sized)}"
        return GatewayInput.parse(text: text, recordFailure: { _ in })
    }

    private static func findCall(_ input: GatewayInput) -> DeviceSet.Call? {
        guard case .request(let request) = input else {
            return nil
        }
        return request.call
    }

    @Test("Only set calls can carry the private transfer credential")
    func transferCredential() throws {
        #expect(Self.parse(headers: "\"x-receptor-transfer\":\"\(Self.proof)\"") == .invalid)
        let call = try #require(Self.findCall(Self.parse(headers: "\(Self.support),\"x-receptor-transfer\":\"\(Self.proof)\"")))
        guard case .member(nil, let proof) = call else {
            Issue.record("Expected a member call without a source")
            return
        }
        let sessions = AgentSessions(instanceId: "instance")
        _ = GatewayReads.markSourceAndRead(sessions: sessions, connectionId: "one", source: nil, proof: proof)
        #expect(sessions.findTransferProof(connectionId: "one")?.value == Self.proof)
        #expect(sessions.findTransferProof(connectionId: "other") == nil)
        #expect(Self.parse(headers: "\(Self.support),\"x-receptor-transfer\":\"short\"") == .invalid)
    }

    @Test("Malformed sources never become clean calls")
    func malformedSources() {
        #expect(Self.parse(headers: "\"x-receptor-read-on\":\"work\"") == .invalid)
        for bad in ["", "all", "work space", String(repeating: "a", count: 65), "work--2", "work\\n", "-work", "work-", "Work"] {
            #expect(Self.parse(headers: "\(Self.support),\"x-receptor-read-on\":\"\(bad)\"") == .invalid, "\(bad)")
        }
        #expect(Self.parse(headers: "\(Self.support),\"x-receptor-read-on\":\"one\",\"X-Receptor-Read-On\":\"two\"") == .invalid)
        #expect(Self.parse(headers: "\(Self.support),\"X-Receptor-Device-Sets\":\"1\"") == .invalid)
        #expect(Self.parse(headers: "\"x-receptor-device-sets\":\"2\"") == .invalid)
        #expect(Self.findCall(Self.parse(headers: "\(Self.support),\"x-receptor-read-on\":\"work-2\""))
            == .member(source: DeviceSet.Handle.find("work-2"), proof: nil))
        #expect(Self.findCall(Self.parse(headers: "\"accept\":\"application/json\"")) == .single)
    }

    @Test("A request that waits for its body keeps its device-set call")
    func awaitingBodyKeepsCall() throws {
        guard case .awaitsBody(let awaiting) = Self.parse(headers: "\(Self.support),\"x-receptor-read-on\":\"tablet\"", bodyBytes: 2) else {
            Issue.record("Expected a request awaiting its body")
            return
        }
        let request = try #require(awaiting.complete(with: GatewayInput.Body(id: Self.id, bytes: Data("{}".utf8))))
        #expect(request.call == .member(source: DeviceSet.Handle.find("tablet"), proof: nil))
    }

    @Test("Handles are short lower-case words joined by single hyphens, and never all")
    func handles() {
        for good in ["a", "work-2", "kitchen", String(repeating: "a", count: 64)] {
            #expect(DeviceSet.Handle.find(good)?.value == good)
        }
        for bad in ["", "all", "a b", "a--b", "-a", "a-", "A", "é", String(repeating: "a", count: 65)] {
            #expect(DeviceSet.Handle.find(bad) == nil, "\(bad)")
        }
    }

    @Test("The end frame reports a read only when the reply did not fail")
    func endFrame() throws {
        func parse(_ frame: String) throws -> [String: JsonValue] {
            try #require(try JsonValue.parseData(Data(frame.utf8)).objectValue)
        }
        #expect(try parse(GatewayReply.buildEnd(id: Self.id))["readUntrusted"] == nil)
        #expect(try parse(GatewayReply.buildEnd(id: Self.id, readUntrusted: true))["readUntrusted"] == .bool(true))
        #expect(try parse(GatewayReply.buildEnd(id: Self.id, readUntrusted: false))["readUntrusted"] == .bool(false))
        let failed = try parse(GatewayReply.buildEnd(id: Self.id, isFailed: true, readUntrusted: true))
        #expect(failed["readUntrusted"] == nil)
        #expect(failed["failed"] == .bool(true))
    }

    @Test("A remote read warns locally without being reported back as a new read")
    func remoteReadWarnsLocally() throws {
        let sessions = AgentSessions(instanceId: "instance")
        let source = try #require(DeviceSet.Handle.find("work-2"))
        let before = GatewayReads.markSourceAndRead(sessions: sessions, connectionId: "target", source: nil, proof: nil)
        let after = GatewayReads.markSourceAndRead(sessions: sessions, connectionId: "target", source: source, proof: nil)
        #expect(sessions.findWarning(connectionId: "target", clientName: "beta") == "beta recently read other people's words on work-2")
        #expect(sessions.isTainted(connectionId: "target"))
        #expect(!sessions.isTainted(connectionId: "another"))
        #expect(!after.hasReadSince(before))
    }

    @Test("A local read during the call, a new process or a running job reports a read")
    func localReadReported() throws {
        let sessions = AgentSessions(instanceId: "instance")
        let source = try #require(DeviceSet.Handle.find("work-2"))
        let start = GatewayReads.markSourceAndRead(sessions: sessions, connectionId: "target", source: source, proof: nil)
        sessions.mark(connectionId: "target", taint: .read(what: "a message", atMs: 0))
        let end = GatewayReads.markSourceAndRead(sessions: sessions, connectionId: "target", source: nil, proof: nil)
        #expect(end.hasReadSince(start))
        #expect(GatewayReads(instanceId: "restarted", localReads: start.localReads, hasRunningJob: false).hasReadSince(start))
        #expect(GatewayReads(instanceId: start.instanceId, localReads: start.localReads, hasRunningJob: true).hasReadSince(start))
        #expect(start.hasReadSince(GatewayReads(instanceId: start.instanceId, localReads: start.localReads, hasRunningJob: true)))
    }
}
