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
                NoticePage(symbolName: AppTab.abilities.symbolName, title: "Choose an ability")
            }
        }
    }
}
