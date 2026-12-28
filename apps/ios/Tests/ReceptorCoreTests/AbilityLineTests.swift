import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct AbilityLineTests {
    private func buildLines(_ ability: IosAbility, _ mode: AgentMode, isOnPhone: Bool = true, isOnForAgent: Bool = true) -> [String?] {
        let record = AgentRecord.build(mode)
        return [
            AbilityLine.build(ability, isOnPhone: isOnPhone, record: record, deviceNoun: "iPhone"),
            AbilityLine.find(ability, isOnForAgent: isOnForAgent, record: record, agentName: "Claude"),
        ]
    }

    @Test func onlyCameraAndAgentNotificationsDoNothingButAct() {
        #expect(IosAbility.allCases.filter(\.isOnlyForActing) == [.agentNotifications, .camera])
    }

    @Test(arguments: [
        (IosAbility.agentNotifications, "Read only can’t post notifications"),
        (.camera, "Read only can’t take photos"),
    ])
    func bothPagesSayWhatReadOnlyCannotDo(ability: IosAbility, line: String) {
        #expect(buildLines(ability, .readOnly) == [line, line])
    }

    @Test(arguments: [IosAbility.agentNotifications, .camera], [AgentMode.careful, .askMeFirst])
    func aModeThatCanActShowsTheUsualLines(ability: IosAbility, mode: AgentMode) {
        #expect(buildLines(ability, mode) == [mode.label, nil])
    }

    @Test func anAbilityThatCanAlsoReadKeepsTheUsualLinesInReadOnly() {
        for ability in IosAbility.allCases where !ability.isOnlyForActing {
            #expect(buildLines(ability, .readOnly) == ["Read only", nil], "\(ability.key)")
        }
    }

    @Test(arguments: [IosAbility.agentNotifications, .camera, .contacts], [AgentMode.readOnly, .careful, .askMeFirst])
    func beingOffWins(ability: IosAbility, mode: AgentMode) {
        #expect(buildLines(ability, mode, isOnPhone: false, isOnForAgent: false) == ["Off on this iPhone", "Off for Claude"])
    }
}
