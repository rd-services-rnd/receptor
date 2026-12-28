import ReceptorCore
import SwiftUI

struct AbilitiesTab: View {
    @State private var selection: IosAbility?

    var body: some View {
        ListDetailTab(selection: selection) {
            AbilitiesView(selection: $selection)
        } detail: {
            if let selection {
                AbilityDetailView(ability: selection)
            } else {
                ContentUnavailableView("Choose an ability", systemImage: AppTab.abilities.symbolName)
                    .background(ReceptorPalette.bg)
            }
        }
    }
}
