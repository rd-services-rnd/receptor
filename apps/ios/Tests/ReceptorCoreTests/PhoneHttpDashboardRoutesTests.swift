import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private struct NarrowVectorFile: Decodable {
    let publicKey: String
    let signedCases: [NarrowVectorCase]
}

private struct NarrowVectorCase: Decodable {
    let phoneId: String
    let seq: Int64
    let kind: String
    let wireJson: String
}

@Suite("Dashboard routes over the gateway") struct PhoneHttpDashboardRoutesTests {
    @Test func blockedAccessAlsoStopsDashboardReadsAndHealth() async throws {
        let harness = PhoneHttpHarness(isBlocked: { true })
        let handler = harness.buildGatewayHandler()
        for path in ["/activity", "/health"] {
            let reply = try await PhoneHttpHarness.sendThroughGateway(handler, method: "GET", path: path)
            #expect(reply.status == PhoneHttpRouter.notFoundStatus)
        }
    }

    private static let noStore: [String: JsonValue] = ["cache-control": .string("no-store"), "pragma": .string("no-cache")]

    private static func loadVectors() throws -> NarrowVectorFile {
        try VectorFiles.decode(NarrowVectorFile.self, from: "relay-narrowing.json")
    }

    @Test("Activity answers a page of entries as JSON with no-store")
    func activityPage() async throws {
        let harness = PhoneHttpHarness()
        let audit = AuditLog(store: InMemoryAuditStore(), clock: PhoneHttpTestClock(state: harness.state))
        audit.record(actor: "owner", action: OwnerAuditAction.accessPause.key, detail: "Everything")
        audit.record(actor: "abc123", action: OwnerAuditAction.cmd.key, detail: "receptor status")
        let handler = harness.buildGatewayHandler(audit: audit)
        let reply = try await PhoneHttpHarness.sendThroughGateway(
            handler, method: "GET", path: "/activity", query: ["limit": "1"]
        )
        #expect(reply.status == 200)
        #expect(reply.headers == Self.noStore.merging(["content-type": .string("application/json")]) { $1 })
        #expect(reply.body == """
        {"entries":[{"action":"cmd","connection":"abc123","detail":"receptor status","outcome":"ok",\
        "seq":2,"ts":1000000,"type":"detail"}],"more":true}
        """)
    }

    @Test("An unreadable Activity query gets 400 as text", arguments: [
        ["limit": "201"], ["before": "0"], ["limit": "ten"],
    ])
    func activityRefused(query: [String: String]) async throws {
        let harness = PhoneHttpHarness()
        let reply = try await PhoneHttpHarness.sendThroughGateway(
            harness.buildGatewayHandler(), method: "GET", path: "/activity", query: query
        )
        #expect(reply.status == 400)
        #expect(reply.body == "This Activity page request can't be read.")
        #expect(reply.headers == Self.noStore.merging(["content-type": .string("text/plain")]) { $1 })
        #expect(harness.state.listFailures() == ["Invalid Activity page request"])
    }

    @Test("A signed narrowing is applied once and answers applied")
    func narrowApplied() async throws {
        let vectors = try Self.loadVectors()
        let harness = PhoneHttpHarness()
        let applied = NarrowingTestBox()
        let seqStore = RemoteSeqTestStore()
        let handler = harness.buildGatewayHandler(
            key: RelayNarrowKey.parse(vectors.publicKey), seqStore: seqStore, applied: applied
        )
        let phone = EnrolledPhone.known(try RelayPhoneId.parse(vectors.signedCases[0].phoneId))
        for vector in vectors.signedCases {
            let reply = try await PhoneHttpHarness.sendThroughGateway(
                handler, method: "POST", path: "/narrow", body: vector.wireJson, phone: phone
            )
            #expect(reply.status == 200)
            #expect(reply.body == "{\"result\":\"applied\"}")
            #expect(reply.headers == Self.noStore.merging(["content-type": .string("application/json")]) { $1 })
        }
        #expect(applied.list().map(\.kind.rawValue) == vectors.signedCases.map(\.kind))
        #expect(seqStore.findStoredSeq() == "4")
        #expect(harness.state.listFailures().isEmpty)
    }

    @Test("A sequence not above the stored one is refused")
    func narrowStale() async throws {
        let vectors = try Self.loadVectors()
        let harness = PhoneHttpHarness()
        let applied = NarrowingTestBox()
        let handler = harness.buildGatewayHandler(
            key: RelayNarrowKey.parse(vectors.publicKey), seqStore: RemoteSeqTestStore(stored: "2"), applied: applied
        )
        let phone = EnrolledPhone.known(try RelayPhoneId.parse(vectors.signedCases[1].phoneId))
        let reply = try await PhoneHttpHarness.sendThroughGateway(
            handler, method: "POST", path: "/narrow", body: vectors.signedCases[1].wireJson, phone: phone
        )
        #expect(reply.body == "{\"result\":\"refused\"}")
        #expect(applied.list().isEmpty)
        #expect(harness.state.listFailures() == ["Remote narrowing refused: sequence not above the last applied"])
    }

    @Test("A narrowing for another phone or with no key built in is refused", arguments: [true, false])
    func narrowBadSignature(hasKey: Bool) async throws {
        let vectors = try Self.loadVectors()
        let harness = PhoneHttpHarness()
        let applied = NarrowingTestBox()
        let handler = harness.buildGatewayHandler(
            key: hasKey ? RelayNarrowKey.parse(vectors.publicKey) : .notBuiltIn, applied: applied
        )
        let reply = try await PhoneHttpHarness.sendThroughGateway(
            handler, method: "POST", path: "/narrow", body: vectors.signedCases[0].wireJson,
            phone: .known(try RelayPhoneId.parse("ba9876543210"))
        )
        #expect(reply.body == "{\"result\":\"refused\"}")
        #expect(applied.list().isEmpty)
        #expect(harness.state.listFailures() == [
            hasKey ? "Remote narrowing refused: signature does not verify" : "Remote narrowing refused: no relay key built in",
        ])
    }

    @Test("A narrowing is refused when the enrolled phone id is unreadable or the sequence can't be saved")
    func narrowUnapplied() async throws {
        let vectors = try Self.loadVectors()
        let harness = PhoneHttpHarness()
        let applied = NarrowingTestBox()
        let handler = harness.buildGatewayHandler(
            key: RelayNarrowKey.parse(vectors.publicKey),
            seqStore: RemoteSeqTestStore(isSaveFailing: true),
            applied: applied
        )
        let body = vectors.signedCases[0].wireJson
        let unreadable = try await PhoneHttpHarness.sendThroughGateway(handler, method: "POST", path: "/narrow", body: body)
        let unsaved = try await PhoneHttpHarness.sendThroughGateway(
            handler, method: "POST", path: "/narrow", body: body,
            phone: .known(try RelayPhoneId.parse(vectors.signedCases[0].phoneId))
        )
        #expect(unreadable.body == "{\"result\":\"refused\"}")
        #expect(unsaved.body == "{\"result\":\"refused\"}")
        #expect(applied.list().isEmpty)
        #expect(harness.state.listFailures() == [
            "Remote narrowing refused: enrolled phone id unreadable", "Remote narrowing refused: sequence not saved",
        ])
    }

    @Test("An unreadable narrowing gets 400 as text, and a large one 413")
    func narrowUnreadable() async throws {
        let harness = PhoneHttpHarness()
        let handler = harness.buildGatewayHandler()
        let unreadable = try await PhoneHttpHarness.sendThroughGateway(
            handler, method: "POST", path: "/narrow", body: "{\"seq\":1,\"kind\":\"resume\",\"ref\":\"\",\"signature\":\"x\"}"
        )
        #expect(unreadable.status == 400)
        #expect(unreadable.body == "This narrowing can't be read.")
        #expect(unreadable.headers == Self.noStore.merging(["content-type": .string("text/plain")]) { $1 })
        let large = try await PhoneHttpHarness.sendThroughGateway(
            handler, method: "POST", path: "/narrow", body: String(repeating: " ", count: 4097)
        )
        #expect(large.status == 413)
        #expect(harness.state.listFailures() == ["Invalid remote narrowing"])
    }

    @Test("The phone's own address never answers Activity or a narrowing", arguments: [
        ("GET", "/activity"), ("POST", "/narrow"), ("GET", "/activity?limit=5"),
    ])
    func localRefuses(method: String, target: String) async throws {
        let response = try await PhoneHttpHarness().send(method, target, body: "{}")
        #expect(response.status == 404)
        #expect(response.toBodyText() == GatewayHttpReplyConstants.notFoundText)
    }
}
