import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

actor PretendPhoneAgents: PhoneAgentsPort {
    private var lists: [PhoneAgentsAnswer<[PhoneAgent]>]
    private let started: PhoneAgentsAnswer<PhoneAdditionTicket>
    private let finished: PhoneAgentsAnswer<String>
    private var beforeFinish: @Sendable () async -> Void = {}
    private(set) var replaced: [String?] = []

    init(
        lists: [PhoneAgentsAnswer<[PhoneAgent]>],
        started: PhoneAgentsAnswer<PhoneAdditionTicket> = .done(AddPhoneFixture.ticket),
        finished: PhoneAgentsAnswer<String> = .done("iphone-2")
    ) {
        self.lists = lists
        self.started = started
        self.finished = finished
    }

    func setBeforeFinish(_ action: @escaping @Sendable () async -> Void) {
        beforeFinish = action
    }

    func listAgents() -> PhoneAgentsAnswer<[PhoneAgent]> {
        lists.count > 1 ? lists.removeFirst() : lists[0]
    }

    func startAddition(agentId: String, replacing device: String?) -> PhoneAgentsAnswer<PhoneAdditionTicket> {
        replaced.append(device)
        return started
    }

    func finishAddition(agentId: String, ticket: String, location: String) async -> PhoneAgentsAnswer<String> {
        await beforeFinish()
        return finished
    }
}

@MainActor
struct AddPhoneFixture {
    nonisolated static let base = "https://phone.example"
    nonisolated static let old = AgentPhone(device: "iphone", name: "iPhone", lastSeenAtMs: CapabilityFixture.nowMs, mayBeReplaced: true)
    nonisolated static let tablet = AgentPhone(device: "tablet", name: "Tablet", lastSeenAtMs: nil)
    nonisolated static let this = AgentPhone(device: "iphone-2", name: "iPhone", lastSeenAtMs: CapabilityFixture.nowMs, isThisPhone: true)

    nonisolated private static let clientId = "https://claude.ai/oauth/client.json"
    nonisolated private static let redirect = "https://claude.ai/api/mcp/auth_callback"

    nonisolated static var ticket: PhoneAdditionTicket {
        var query = URLComponents()
        query.queryItems = [
            URLQueryItem(name: "client_id", value: clientId),
            URLQueryItem(name: "redirect_uri", value: redirect),
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "code_challenge_method", value: "S256"),
            URLQueryItem(name: "code_challenge", value: OAuthCrypto.sha256Base64Url(SignInFixture.verifier)),
            URLQueryItem(name: "state", value: "0123456789abcdef0123456789abcdef"),
            URLQueryItem(name: "resource", value: "\(base)/mcp"),
        ]
        return PhoneAdditionTicket(ticket: "sealed", authorizeQuery: query.percentEncodedQuery ?? "")
    }

    nonisolated static func buildList(_ phones: [AgentPhone], state: PhoneAgent.State = .signedIn) -> PhoneAgentsAnswer<[PhoneAgent]> {
        .done([PhoneAgent(id: "00112233445566778899aabbccddeeff", appHost: ConnectApp.claude.host, state: state, phones: phones)])
    }

    let owner: AskOnSwitchFixture
    let signIn: SignInFixture
    let addPhone: AddPhoneModel

    init(_ agents: PretendPhoneAgents) throws {
        owner = try AskOnSwitchFixture()
        signIn = SignInFixture(model: owner.model)
        let router = PhoneHttpRouter(
            mcp: McpServer(
                host: EmptyToolHost(), serverName: "Receptor", serverVersion: "test", instructions: "", recordInputFailure: { _ in }
            ),
            authority: try #require(owner.model.authority),
            readHealth: { [:] },
            metadata: ClientMetadataFetch(
                resolve: { _ in [[160, 79, 104, 10]] },
                download: { _, _ in
                    let document = #"{"client_id":"\#(Self.clientId)","client_name":"Claude","redirect_uris":["\#(Self.redirect)"]}"#
                    return ClientMetadataDownload(status: 200, body: Data(document.utf8))
                },
                recordFailure: { _ in }
            ),
            recordInputFailure: { _ in },
            recordFailure: { _ in }
        )
        addPhone = AddPhoneModel(owner: owner.model, router: router, base: Self.base) { agents }
    }

    func approve(_ pending: PendingAuthorization) async -> OwnerProof {
        await owner.model.approveSignIn(id: pending.id, mode: ModeOption.atSignIn.mode, abilities: [], turningOn: nil)
    }
}
