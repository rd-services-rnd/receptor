import Foundation
import ReceptorProtocol
@testable import ReceptorCore

enum PhoneAgentsFixture {
    static let agentId = "00112233445566778899aabbccddeeff"
    static let state = "0123456789abcdef0123456789abcdef"

    static func buildPhone(
        _ device: String, name: String? = nil, isThis: Bool = false, isSignedOut: Bool = false, mayBeReplaced: Bool = false
    ) -> AgentPhone {
        AgentPhone(
            device: device, name: name ?? device, lastSeenAtMs: 1, isThisPhone: isThis,
            isSignedOut: isSignedOut, mayBeReplaced: mayBeReplaced
        )
    }

    static func buildAgent(
        _ phones: [AgentPhone], id: String = agentId, host: String? = "claude.ai", state: PhoneAgent.State = .signedIn
    ) -> PhoneAgent {
        PhoneAgent(id: id, appHost: host, state: state, phones: phones)
    }

    static func buildChoice(_ others: [AgentPhone], app: ConnectApp = .claude) -> AddPhoneChoice {
        AddPhoneChoice(app: app, agentId: agentId, others: others)
    }

    static func buildQuery(redirect: String = PhoneHttpHarness.redirect, resource: String = PhoneHttpHarness.base + "/mcp") -> String {
        PhoneHttpHarness.buildForm([
            ("client_id", ClientMetadataFetchTests.clientId),
            ("redirect_uri", redirect),
            ("response_type", "code"),
            ("code_challenge_method", "S256"),
            ("code_challenge", OAuthCrypto.sha256Base64Url(PhoneHttpHarness.verifier)),
            ("state", state),
            ("resource", resource),
        ])
    }
}

actor FakePhoneAgents: PhoneAgentsPort {
    struct Finish: Equatable {
        let ticket: String
        let location: String
    }

    private let started: PhoneAgentsAnswer<PhoneAdditionTicket>
    private var finishAnswers: [PhoneAgentsAnswer<String>]
    private(set) var replaced: [String?] = []
    private(set) var finishes: [Finish] = []
    private var waiter: CheckedContinuation<Void, Never>?

    init(
        started: PhoneAgentsAnswer<PhoneAdditionTicket> = .done(
            PhoneAdditionTicket(ticket: "sealed", authorizeQuery: PhoneAgentsFixture.buildQuery())
        ),
        finishAnswers: [PhoneAgentsAnswer<String>] = [.done("iphone")]
    ) {
        self.started = started
        self.finishAnswers = finishAnswers
    }

    func listAgents() -> PhoneAgentsAnswer<[PhoneAgent]> { .done([]) }

    func startAddition(agentId: String, replacing device: String?) -> PhoneAgentsAnswer<PhoneAdditionTicket> {
        replaced.append(device)
        return started
    }

    func finishAddition(agentId: String, ticket: String, location: String) -> PhoneAgentsAnswer<String> {
        finishes.append(Finish(ticket: ticket, location: location))
        waiter?.resume()
        waiter = nil
        return finishAnswers.count > 1 ? finishAnswers.removeFirst() : finishAnswers[0]
    }

    func waitForFinish() async {
        guard finishes.isEmpty else { return }
        await withCheckedContinuation { waiter = $0 }
    }
}
