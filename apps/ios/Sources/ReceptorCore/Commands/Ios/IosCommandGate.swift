import Foundation
import ReceptorProtocol

public enum IosCommandGate {
    public static func decide(
        call: IosCommandCall,
        agent: AgentRecord,
        isPausedEverywhere: Bool,
        isAgentPaused: Bool,
        deviceAbilities: Set<IosAbility>,
        agentAbilities: Set<IosAbility>,
        canAskToChange: Bool
    ) -> IosGateDecision {
        let command = call.command
        if !command.isPauseExempt {
            if isPausedEverywhere {
                return .refuse(.pausedEverywhere)
            }
            if isAgentPaused {
                return .refuse(.agentPaused)
            }
        }
        if let ability = call.ability {
            if !deviceAbilities.contains(ability) {
                return .refuse(.deviceAbilityOff(ability))
            }
            if !agentAbilities.contains(ability) {
                return .refuse(.agentAbilityOff(ability))
            }
        }
        let decision = decideByMode(tier: call.gateTier, settings: agent.settings)
        if case .refuse = decision {
            return decision
        }
        guard command.changeKind != nil else {
            return decision
        }
        if let ability = command.ability, !canAskToChange {
            return .refuse(.changesOff(ability))
        }
        return decision == .run ? .ask(.outbound) : decision
    }

    public static func decideByMode(tier: CommandTier, settings: AgentSettings) -> IosGateDecision {
        if tier == .metadata {
            return .run
        }
        if !settings.canAct && tier.level >= CommandTier.act.level {
            return .refuse(.readOnly)
        }
        if settings.asksEveryStep {
            return .ask(.everyStep)
        }
        if tier == .outbound {
            return .ask(.outbound)
        }
        return .run
    }
}
