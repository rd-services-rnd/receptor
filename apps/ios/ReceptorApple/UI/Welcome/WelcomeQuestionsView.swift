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
                purpose
            } else {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ScreenHeading(title: "What would you like to ask first?")
                    purpose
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

    private var purpose: some View {
        Text("Receptor lets Claude or ChatGPT look things up on your \(DeviceWord.noun).")
            .font(ReceptorType.body)
            .foregroundStyle(ReceptorPalette.text2)
    }

    private var cards: some View {
        QuestionCards(questions: SetupQuestion.listOffered(isOnDevice: canAnswer), shownId: $shownId)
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
        Button("Help me choose") { onStart(nil) }
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeHelpMeChoose)
        Button("See everything it can do", action: onShowAbilities)
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeShowAbilities)
    }
}
