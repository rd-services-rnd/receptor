public struct AgentUse: Equatable, Sendable {
    public let connectionId: String
    public let ability: IosAbility?
    public let canPopUp: Bool

    public static func call(connectionId: String) -> AgentUse {
        AgentUse(connectionId: connectionId, ability: nil, canPopUp: false)
    }

    public static func view(_ ability: IosAbility, connectionId: String) -> AgentUse {
        AgentUse(connectionId: connectionId, ability: ability, canPopUp: true)
    }

    public static func command(_ call: IosCommandCall, connectionId: String) -> AgentUse? {
        call.ability.map { AgentUse(connectionId: connectionId, ability: $0, canPopUp: !call.command.asksThroughNotice) }
    }
}
