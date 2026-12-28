import ReceptorCore
import SwiftUI

struct AbilitiesStack: View {
    @State private var path = NavigationPath()

    var body: some View {
        NavigationStack(path: $path) {
            AbilitiesView(selection: PushingSelection.build(onto: $path))
                .navigationDestination(for: IosAbility.self) { ability in
                    AbilityDetailView(ability: ability)
                }
        }
    }
}
