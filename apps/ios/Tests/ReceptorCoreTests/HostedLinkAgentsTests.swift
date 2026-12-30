import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite struct HostedLinkAgentsTests {
    private static let enrolment = HostedEnrolment(
        control: "relay.example.test", id: "0123456789ab", secret: String(repeating: "a", count: 64), host: "phone.example.test"
    )

    private func build(_ http: FakeHttpPort, enrolment: HostedEnrolment? = enrolment) -> HostedLink {
        HostedLink(
            control: "relay.example.test",
            pass: .none,
            store: InMemoryEnrolmentStore(enrolment: enrolment),
            gateway: GatewayLink(handler: NoOpRequestHandler(), reportUsageLimit: { _ in }, recordFailure: { _ in }),
            http: http,
            webSocket: FakeWebSocketPort { _, _ in FakeWebSocketSession() },
            recordFailure: { _ in }
        )
    }

    private func answering(_ status: Int, _ body: String) -> FakeHttpPort {
        FakeHttpPort { _, _ in GatewayHttpResponse(status: status, body: body) }
    }

    private static func loadContract() throws -> [String: JsonValue] {
        let file = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
            .appendingPathComponent("../../../../protocol/phone-agents.json").standardizedFileURL
        return try #require(JsonValue.parseData(Data(contentsOf: file)).objectValue)
    }

    private static func find(_ path: String...) throws -> JsonValue {
        var value = JsonValue.object(try loadContract())
        for key in path {
            value = try #require(value.objectValue?[key])
        }
        return value
    }

    private static func toText(_ value: JsonValue) throws -> String {
        String(decoding: try value.toJsonData(), as: UTF8.self)
    }

    @Test func everyListInTheContractIsReadAsTheOwnerShouldSeeIt() async throws {
        let replies = try #require(try Self.find("list", "exampleReplies").objectValue)
        var steps: [String: AddPhoneStep] = [:]
        for (name, reply) in replies {
            let link = build(answering(200, try Self.toText(reply)))
            let answer = await link.listAgents()
            steps[name] = AddPhoneStep.decide(answer, app: name == "the app has to connect again" ? .chatGpt : .claude)
        }
        #expect(steps["this phone is already on it"] == .isHere)
        #expect(steps["the app has to connect again"] == .connectAgain)
        #expect(steps["nothing is connected"] == .notAdded)
        #expect(steps["its only phone was replaced and it is waiting for this one"] == .choose(PhoneAgentsFixture.buildChoice([])))
        guard case .choose(let choice) = steps["one phone was wiped and this one is new"] else {
            Issue.record("Expected a choice")
            return
        }
        #expect(choice.others.map(\.device) == ["iphone", "tablet"])
        #expect(choice.isReplaceFirst)
    }

    @Test func theCallsAreMadeAsTheContractSaysAndSignedAsThisPhone() async throws {
        let http = FakeHttpPort { attempt, _ in
            switch attempt {
            case 1: GatewayHttpResponse(status: 200, body: #"{"agents":[]}"#)
            case 2, 3: GatewayHttpResponse(status: 200, body: try Self.toText(try Self.find("start", "exampleReply")))
            default: GatewayHttpResponse(status: 200, body: try Self.toText(try Self.find("finish", "exampleReply")))
            }
        }
        let link = build(http)
        #expect(await link.listAgents() == .done([]))
        guard case .done(let ticket) = await link.startAddition(agentId: PhoneAgentsFixture.agentId, replacing: nil) else {
            Issue.record("Expected a ticket")
            return
        }
        _ = await link.startAddition(agentId: PhoneAgentsFixture.agentId, replacing: "iphone")
        #expect(PhoneAddition.returns(ticket.authorizeQuery, to: .claude))
        #expect(await link.finishAddition(agentId: PhoneAgentsFixture.agentId, ticket: ticket.ticket, location: "https://claude.ai/x") == .done("iphone"))

        let base = "https://relay.example.test/v1/phone/agents"
        let requests = await http.requests
        #expect(requests.map(\.method) == ["GET", "POST", "POST", "POST"])
        #expect(requests.map(\.url) == [base] + ["addition", "addition", "addition/finish"].map { "\(base)/\(PhoneAgentsFixture.agentId)/\($0)" })
        #expect(requests.allSatisfy { $0.headers["authorization"] == HostedLink.bearer(for: Self.enrolment) })
        #expect(requests[1].body == "{}")
        #expect(requests[2].body == #"{"replaces":"iphone"}"#)
        #expect(try JsonValue.parseData(Data(try #require(requests[3].body).utf8)).objectValue == [
            "ticket": .string("sealed-ticket"), "location": .string("https://claude.ai/x"),
        ])
    }

    @Test(arguments: PhoneAgentsRefusal.allCases)
    func aRefusalIsReadFromItsFieldWhateverTheStatus(refusal: PhoneAgentsRefusal) async {
        for status in [400, 404, 409, 503] {
            let link = build(answering(status, #"{"error":"\#(refusal.rawValue)"}"#))
            #expect(await link.startAddition(agentId: "a", replacing: nil) == .refused(refusal))
        }
    }

    @Test func todaysRelayWithoutTheCallsIsToldApartFromATroubledOne() async {
        #expect(await build(answering(404, "Not found")).listAgents() == .unsupported)
        #expect(await build(answering(404, #"{"error":"brand_new"}"#)).listAgents() == .lost)
        #expect(await build(answering(401, "")).listAgents() == .lost)
        #expect(await build(answering(500, "")).listAgents() == .lost)
        #expect(await build(answering(200, "{}")).listAgents() == .lost)
        #expect(await build(FakeHttpPort { _, _ in throw URLError(.notConnectedToInternet) }).listAgents() == .lost)
        let http = FakeHttpPort()
        #expect(await build(http, enrolment: nil).listAgents() == .lost)
        #expect(await http.requests.isEmpty)
    }

    @Test func linkingSaysThisPhoneCanAddItself() throws {
        let grant = try #require(GatewayGrant.find("user_example." + String(repeating: "c", count: 64)))
        let fields = HostedEnrolPass.signIn(.init(grant: grant, verifier: String(repeating: "v", count: 43))).toEnrolFields()
        #expect(fields.map(JsonValue.object) == (try Self.find("enrol", "exampleRequest")))
    }
}
