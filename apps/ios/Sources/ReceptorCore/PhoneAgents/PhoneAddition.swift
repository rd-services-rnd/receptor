import Foundation
import ReceptorProtocol

public protocol PhoneAgentsPort: Sendable {
    func listAgents() async -> PhoneAgentsAnswer<[PhoneAgent]>
    func startAddition(agentId: String, replacing device: String?) async -> PhoneAgentsAnswer<PhoneAdditionTicket>
    func finishAddition(agentId: String, ticket: String, location: String) async -> PhoneAgentsAnswer<String>
}

extension HostedLink: PhoneAgentsPort {}

public enum PhoneAdditionOutcome: Equatable, Sendable {
    case added
    case cancelled
    case refused(PhoneAgentsRefusal)
    case unsupported
    case lost
}

public struct PhoneAddition: Sendable {
    static let maxFinishTries = 15
    static let finishAgainInMs: Int64 = 2_000

    private let agents: any PhoneAgentsPort
    private let router: PhoneHttpRouter
    private let base: String
    private let sleeper: any GatewaySleeper

    public init(
        agents: any PhoneAgentsPort,
        router: PhoneHttpRouter,
        base: String,
        sleeper: any GatewaySleeper = SystemGatewaySleeper()
    ) {
        self.agents = agents
        self.router = router
        self.base = base
        self.sleeper = sleeper
    }

    public func run(_ choice: AddPhoneChoice, replacing phone: AgentPhone?) async -> PhoneAdditionOutcome {
        let ticket: PhoneAdditionTicket
        switch await agents.startAddition(agentId: choice.agentId, replacing: phone?.device) {
        case .done(let started): ticket = started
        case .refused(let refusal): return .refused(refusal)
        case .unsupported: return .unsupported
        case .lost: return .lost
        }
        guard Self.returns(ticket.authorizeQuery, to: choice.app), let location = await askOwner(ticket.authorizeQuery) else {
            return .refused(.notApproved)
        }
        guard !Self.isRefusedByOwner(location) else {
            let agents = agents
            Task { await agents.finishAddition(agentId: choice.agentId, ticket: ticket.ticket, location: location) }
            return .cancelled
        }
        return await finish(choice, ticket: ticket.ticket, location: location)
    }

    static func returns(_ query: String, to app: ConnectApp) -> Bool {
        guard let host = app.host, let redirect = GatewayInput.parseQuery(query)?["redirect_uri"] else {
            return false
        }
        return URLComponents(string: redirect)?.host == host
    }

    private static func isRefusedByOwner(_ location: String) -> Bool {
        URLComponents(string: location)?.queryItems?.contains { $0.name == "error" } == true
    }

    private func askOwner(_ query: String) async -> String? {
        var reply = await router.authorizeOwnPhone(query: query, base: base)
        while let pendingId = reply.pendingId, !Task.isCancelled {
            reply = await router.waitForOwner(pendingId: pendingId)
        }
        return reply.redirect
    }

    private func finish(_ choice: AddPhoneChoice, ticket: String, location: String) async -> PhoneAdditionOutcome {
        for attempt in 1...Self.maxFinishTries {
            switch await agents.finishAddition(agentId: choice.agentId, ticket: ticket, location: location) {
            case .done: return .added
            case .refused(let refusal) where refusal.keepsTheTicket && attempt < Self.maxFinishTries:
                do {
                    try await sleeper.sleep(milliseconds: Self.finishAgainInMs)
                } catch {
                    return .refused(refusal)
                }
            case .refused(let refusal): return .refused(refusal)
            case .unsupported: return .unsupported
            case .lost: return .lost
            }
        }
        return .lost
    }
}
