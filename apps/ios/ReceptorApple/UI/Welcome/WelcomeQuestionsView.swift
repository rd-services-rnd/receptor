import ReceptorCore
import SwiftUI

struct WelcomeQuestionsView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dynamicTypeSize) private var textSize
    let onStart: (SetupQuestion?) -> Void
    let onShowAbilities: () -> Void
    let onSignIn: () -> Void
    @State private var shownId = SetupQuestion.all.first?.id

    var body: some View {
        CardScreen {
            if textSize.isAccessibilitySize {
                ScreenHeading(title: "Pick a question")
                cards
                buildText(purpose)
            } else {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ScreenHeading(title: "What would you like to ask first?")
                    buildText("\(purpose) Swipe or tap a picture to pick one.")
                }
                cards
            }
            PageActionsAtLargeText { actions }
        }
        .brandTitle("Receptor")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("Sign in", action: onSignIn)
                    .accessibilityIdentifier(ScreenIds.welcomeSignIn)
            }
        }
        .actionsAtStandardText { actions }
        .screenId(ScreenIds.welcome)
    }

    private var purpose: String {
        "Receptor lets Claude or ChatGPT answer from your \(DeviceWord.noun)."
    }

    private var cards: some View {
        QuestionCards(questions: SetupQuestion.listOffered(isOnDevice: canAnswer), shownId: $shownId)
    }

    private func buildText(_ line: String) -> some View {
        Text(line)
            .font(ReceptorType.body)
            .foregroundStyle(ReceptorPalette.text2)
    }

    private func canAnswer(from ability: IosAbility) -> Bool {
        ability == .motion ? SystemMotionSource.canCountSteps : model.isOnDevice(ability)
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
