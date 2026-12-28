import ReceptorCore
import SwiftUI

struct AgentChoiceCard: View {
    @Environment(OwnerModel.self) private var model
    let ability: IosAbility
    @Binding var choices: AgentChoices

    var body: some View {
        Card {
            ForEach(model.agents) { agent in
                if agent.id != model.agents.first?.id {
                    Divider()
                }
                ToggleRow(isOn: Binding(
                    get: { choices.isOn(agent, for: ability) },
                    set: { choices.set(agent, isOn: $0) }
                )) {
                    TwoLineText(title: agent.name, detail: AbilityLine.build(
                        ability,
                        isOnPhone: true,
                        record: agent.access.record,
                        deviceNoun: DeviceWord.noun
                    ))
                }
                .cardRow()
                .accessibilityIdentifier(ScreenIds.shareAgent(agent.id))
            }
        }
    }
}
