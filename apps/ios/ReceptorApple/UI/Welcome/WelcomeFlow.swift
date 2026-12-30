import ReceptorCore
import SwiftUI

struct WelcomeFlow: View {
    let onStart: (SetupQuestion?) -> Void
    let onSignIn: () -> Void
    @State private var areAbilitiesShown = false

    var body: some View {
        NavigationStack {
            WelcomeQuestionsView(
                onStart: onStart,
                onShowAbilities: { areAbilitiesShown = true },
                onSignIn: onSignIn
            )
            .navigationDestination(isPresented: $areAbilitiesShown) {
                WelcomeAbilitiesView { onStart(nil) }
            }
        }
        .tint(ReceptorPalette.text)
    }
}
