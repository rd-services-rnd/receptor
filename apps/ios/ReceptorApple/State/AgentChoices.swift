import ReceptorCore

struct AgentChoices: Equatable {
    private var chosen: [String: Bool]

    init(startingAgentId: String? = nil) {
        chosen = startingAgentId.map { [$0: true] } ?? [:]
    }

    func isOn(_ agent: AgentSummary, for ability: IosAbility) -> Bool {
        chosen[agent.id] ?? agent.access.abilities.contains(ability)
    }

    mutating func set(_ agent: AgentSummary, isOn: Bool) {
        chosen[agent.id] = isOn
    }

    func buildShares(_ ability: IosAbility, agents: [AgentSummary]) -> [AgentShare] {
        agents.map { AgentShare(connectionId: $0.id, name: $0.savedName, isOn: isOn($0, for: ability)) }
    }
}
