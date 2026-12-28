import Foundation
import ReceptorProtocol

public enum AgentChange: Sendable, Equatable, Hashable {
    case useMode(AgentMode)
    case narrowTo(AgentMode)
    case setAsking(Outbound, isOn: Bool)
    case setAsksAfterReading(Bool)
    case setAnyApp(Bool)
    case setInternet(InternetAccess)

    public static func listModesNeedingFingerprint(before: AgentRecord) -> [AgentMode] {
        AgentMode.allCases.filter { AgentChange.useMode($0).plan(before: before).needsFingerprint }
    }

    public func plan(before: AgentRecord) -> AgentPlan {
        switch self {
        case .useMode(let mode):
            return AgentPlan.build(before: before, after: AgentRecord.build(mode))
        case .narrowTo(let mode):
            let target = before.settings.toNoWider(than: mode.settings)
            let choice: AgentModeChoice
            if target == before.settings {
                choice = before.choice
            } else if target == mode.settings {
                choice = .named(mode)
            } else {
                choice = .custom
            }
            return AgentPlan.build(before: before, after: AgentRecord(choice: choice, settings: target))
        case .setAsking, .setAsksAfterReading, .setAnyApp, .setInternet:
            let after = applySingle(to: before.settings)
            if after == before.settings {
                return AgentPlan.build(before: before, after: before)
            }
            return AgentPlan.build(
                before: before,
                after: AgentRecord(choice: .custom, settings: after.updating(usesRiskyAbilities: false))
            )
        }
    }

    private func applySingle(to settings: AgentSettings) -> AgentSettings {
        switch self {
        case .setAsking(let kind, let isOn):
            let updatedAsking = isOn ? settings.asking.union([kind]) : settings.asking.subtracting([kind])
            return settings.updating(asking: updatedAsking)
        case .setAsksAfterReading(let isOn):
            return settings.updating(
                asksAfterReading: isOn,
                messagingApps: settings.messagingApps.toAfterReadingSwitch(isOn)
            )
        case .setAnyApp(let isOn):
            return settings.updating(canUseAnyApp: isOn)
        case .setInternet(let access):
            if !settings.code.runsCode {
                return settings
            }
            return settings.updating(
                code: access == .anySite ? .online : .offline,
                internet: access
            )
        case .useMode, .narrowTo:
            return settings
        }
    }
}
