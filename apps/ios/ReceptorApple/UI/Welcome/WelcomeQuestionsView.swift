import ReceptorCore
import SwiftUI

struct WelcomeQuestionsView: View {
    @Environment(OwnerModel.self) private var model
    let onStart: (SetupQuestion?) -> Void
    let onShowAbilities: () -> Void
    let onSignIn: () -> Void
    @State private var shownId = SetupQuestion.all.first?.id

    var body: some View {
        CardScreen {
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                HStack(spacing: Dimens.labelGap) {
                    ReceptorMark()
                    Text("Receptor")
                        .font(ReceptorType.brand)
                }
                .accessibilityElement(children: .combine)
                ScreenHeading(title: "What would you like to ask first?")
                Text("Receptor lets Claude or ChatGPT answer from your \(DeviceWord.noun). Swipe to pick one.")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            .foregroundStyle(ReceptorPalette.text)
            QuestionCards(questions: SetupQuestion.listOffered(isOnDevice: model.isOnDevice), shownId: $shownId)
            PageActionsAtLargeText { actions }
        }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("Sign in", action: onSignIn)
                    .accessibilityIdentifier(ScreenIds.welcomeSignIn)
            }
        }
        .actionsAtStandardText { actions }
        .screenId(ScreenIds.welcome)
    }

    @ViewBuilder
    private var actions: some View {
        if let shown = SetupQuestion.find(id: shownId) {
            Button(shown.startLabel) { onStart(shown) }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .accessibilityIdentifier(ScreenIds.welcomeStart)
        }
        Button("Help me choose with my AI app") { onStart(nil) }
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeHelpMeChoose)
        Button("See everything it can do", action: onShowAbilities)
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeShowAbilities)
        Text("You’ll need a Receptor account to connect your AI app.")
            .font(ReceptorType.second)
            .foregroundStyle(ReceptorPalette.text2)
            .multilineTextAlignment(.center)
    }
}
