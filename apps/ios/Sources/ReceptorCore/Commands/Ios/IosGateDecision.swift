import Foundation
import ReceptorProtocol

public enum IosGateDecision: Sendable, Equatable {
    case run
    case ask(IosAskReason)
    case refuse(IosGateRefusal)
}

public enum IosAskReason: Sendable, Equatable, Hashable {
    case everyStep
    case outbound
}

public enum IosGateRefusal: Error, Sendable, Equatable, Hashable {
    case pausedEverywhere
    case agentPaused
    case deviceAbilityOff(IosAbility)
    case agentAbilityOff(IosAbility)
    case readOnly
    case changesOff(IosAbility)

    public var reason: RefusalReason {
        switch self {
        case .pausedEverywhere, .agentPaused: .paused
        case .deviceAbilityOff, .agentAbilityOff, .changesOff: .abilityOff
        case .readOnly: .readOnly
        }
    }

    public var exitCode: ExitCode {
        reason.exitCode
    }

    public func buildFailure(ownerName: String, clientName: String) -> CommandFailure {
        switch self {
        case .pausedEverywhere:
            Reasons.fail(
                reason,
                "\(ownerName) paused Receptor on the phone.",
                hint: "Nothing will work until they resume it in the Receptor app."
            )
        case .agentPaused:
            Reasons.fail(
                reason,
                "\(ownerName) paused \(clientName) on the phone.",
                hint: "Nothing will work for this agent until they resume it in the Receptor app."
            )
        case .deviceAbilityOff(let ability):
            Reasons.fail(
                reason,
                "\(ownerName) hasn't shared \(ability.label) on this phone.",
                hint: "\(ownerName) can share it in Receptor, under Abilities."
            )
        case .agentAbilityOff(let ability):
            Reasons.fail(
                reason,
                "\(clientName) may not use \(ability.label).",
                hint: "\(ownerName) can allow it in Receptor, on \(clientName)'s page."
            )
        case .changesOff(let ability):
            Reasons.fail(
                reason,
                "\(clientName) may read \(ability.label) but not ask to change it.",
                hint: "\(ownerName) can allow it in Receptor, on \(clientName)'s page."
            )
        case .readOnly:
            Reasons.fail(
                reason,
                "This agent is set to Read only.",
                hint: "\(ownerName) can change it in Receptor, on \(clientName)'s page."
            )
        }
    }
}
