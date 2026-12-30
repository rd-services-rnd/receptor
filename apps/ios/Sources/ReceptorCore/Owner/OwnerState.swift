import Foundation
import ReceptorProtocol

public struct OwnerState: Codable, Sendable, Equatable, Hashable {
    public let hasFinishedWelcome: Bool
    public let pause: OwnerPause
    let deviceAbilities: Set<IosAbility>
    public let agents: [String: AgentAccess]
    public let healthConsent: HealthConsent?

    public init(
        hasFinishedWelcome: Bool,
        pause: OwnerPause,
        deviceAbilities: Set<IosAbility>,
        agents: [String: AgentAccess],
        healthConsent: HealthConsent? = nil
    ) {
        self.hasFinishedWelcome = hasFinishedWelcome
        self.pause = pause
        self.deviceAbilities = deviceAbilities
        self.agents = agents
        self.healthConsent = healthConsent
    }

    public static let initial = OwnerState(hasFinishedWelcome: false, pause: .on, deviceAbilities: [], agents: [:])

    public func findAgent(_ connectionId: String) -> AgentAccess? {
        agents[connectionId]
    }

    public func isPaused(connectionId: String) -> Bool {
        pause.isPaused || findAgent(connectionId)?.pause.isPaused == true
    }

    public var isSetUp: Bool {
        hasFinishedWelcome || !agents.isEmpty
    }

    public var canTellProblems: Bool {
        !pause.isPaused && isSetUp
    }

    public func with(
        hasFinishedWelcome: Bool? = nil,
        pause: OwnerPause? = nil,
        deviceAbilities: Set<IosAbility>? = nil,
        agents: [String: AgentAccess]? = nil
    ) -> OwnerState {
        OwnerState(
            hasFinishedWelcome: hasFinishedWelcome ?? self.hasFinishedWelcome,
            pause: pause ?? self.pause,
            deviceAbilities: deviceAbilities ?? self.deviceAbilities,
            agents: agents ?? self.agents,
            healthConsent: healthConsent
        )
    }

    public func decide(call: IosCommandCall, connectionId: String) -> IosGateDecision {
        guard let agent = findAgent(connectionId) else {
            return .refuse(.agentPaused)
        }
        return IosCommandGate.decide(
            call: call,
            agent: agent.record,
            isPausedEverywhere: pause.isPaused,
            isAgentPaused: agent.pause.isPaused,
            deviceAbilities: usableDeviceAbilities,
            agentAbilities: agent.abilities,
            canAskToChange: agent.canAskToChange
        )
    }

    public var hasHealthConsent: Bool {
        healthConsent?.isCurrent == true
    }

    public var usableDeviceAbilities: Set<IosAbility> {
        hasHealthConsent ? deviceAbilities : deviceAbilities.subtracting([.health])
    }

    public func canUseHealth(connectionId: String) -> Bool {
        usableDeviceAbilities.contains(.health) && findAgent(connectionId)?.abilities.contains(.health) == true
    }

    func withHealth(consent: HealthConsent) -> OwnerState {
        OwnerState(
            hasFinishedWelcome: hasFinishedWelcome,
            pause: pause,
            deviceAbilities: deviceAbilities.union([.health]),
            agents: agents,
            healthConsent: consent
        )
    }

    func withoutHealth() -> OwnerState {
        OwnerState(
            hasFinishedWelcome: hasFinishedWelcome,
            pause: pause,
            deviceAbilities: deviceAbilities.subtracting([.health]),
            agents: agents.mapValues { $0.with(abilities: $0.abilities.subtracting([.health])) },
            healthConsent: nil
        )
    }

    public func listAgentsUsing(_ ability: IosAbility) -> [String] {
        agents.filter { $0.value.abilities.contains(ability) }.map(\.key).sorted()
    }
}
