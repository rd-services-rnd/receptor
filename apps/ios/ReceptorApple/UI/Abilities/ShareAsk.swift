import ReceptorCore
import SwiftUI

struct ShareAsk: Identifiable {
    let ability: IosAbility
    var startingAgentId: String?

    var id: String { ability.key }
}

extension View {
    func shareSheet(_ ask: Binding<ShareAsk?>) -> some View {
        sheet(item: ask) { shown in
            if shown.ability == .health {
                HealthConsentView(choices: AgentChoices(startingAgentId: shown.startingAgentId))
            } else {
                ShareAbilitySheet(ability: shown.ability, choices: AgentChoices(startingAgentId: shown.startingAgentId))
            }
        }
        .onHomeOpening { ask.wrappedValue = nil }
    }
}
