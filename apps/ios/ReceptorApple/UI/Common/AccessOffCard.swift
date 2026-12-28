import ReceptorCore
import SwiftUI

struct AccessOffCard: View {
    let abilities: [IosAbility]
    @Environment(\.openURL) private var openURL

    var body: some View {
        ProblemCard(words: .buildAccessOff(abilities), tone: .ask) {
            Button("Open Settings") { SystemSettings.open(.app, with: openURL) }
                .accessibilityIdentifier(ScreenIds.accessOpenSettings)
        }
    }
}
