import ReceptorCore
import SwiftUI

struct FullAccessNote: View {
    @Environment(OwnerModel.self) private var model
    let abilities: Set<IosAbility>
    let agentName: String
    let isReadOnly: Bool
    @State private var hasAsked = false

    var body: some View {
        if let ability = abilities.first(where: FullAccessAsk.isMade), !hasAsked {
            Text(FullAccessAsk.build(agentName: agentName, isReadOnly: isReadOnly, deviceNoun: DeviceWord.noun))
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text)
                .accessibilityIdentifier(ScreenIds.fullAccessNote)
                .task { hasAsked = await model.accessAsker.findAccess(ability) != .notAsked }
        }
    }
}
