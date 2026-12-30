import SwiftUI

struct AccessOffCard: View {
    let words: ProblemWords
    @Environment(\.openURL) private var openURL

    var body: some View {
        ProblemCard(words: words, tone: .ask) {
            Button("Open Settings") { SystemSettings.open(.app, with: openURL) }
                .accessibilityIdentifier(ScreenIds.accessOpenSettings)
        }
    }
}
