import ReceptorProtocol

public enum AbilityLine {
    public static func build(
        _ ability: IosAbility,
        isOnPhone: Bool,
        record: AgentRecord,
        deviceNoun: String
    ) -> String {
        isOnPhone ? findReadOnly(ability, record: record) ?? record.view.label : "Off on this \(deviceNoun)"
    }

    public static func find(
        _ ability: IosAbility,
        isOnForAgent: Bool,
        record: AgentRecord,
        agentName: String
    ) -> String? {
        isOnForAgent ? findReadOnly(ability, record: record) : "Off for \(agentName)"
    }

    private static func findReadOnly(_ ability: IosAbility, record: AgentRecord) -> String? {
        ability.isOnlyForActing && !record.settings.canAct ? "Read only can’t \(ability.act)" : nil
    }
}

extension IosAbility {
    var isOnlyForActing: Bool {
        let commands = IosCommand.allCases.filter { $0.ability == self }
        return !commands.isEmpty && commands.allSatisfy { $0.tier.level >= CommandTier.act.level }
    }

    fileprivate var act: String {
        switch self {
        case .agentNotifications: "post notifications"
        case .camera: "take photos"
        case .contacts, .calendar, .reminders, .location, .photos, .files, .motion, .health, .shortcuts: "make changes"
        }
    }
}
