import ReceptorCore
import SwiftUI

struct WelcomeQuestionsView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(SetupModel.self) private var setup
    let isSignedIn: Bool
    @State private var shownId: SetupQuestion.ID?
    @State private var areAbilitiesShown = false

    init(attempt: SetupAttempt, isSignedIn: Bool) {
        self.isSignedIn = isSignedIn
        _shownId = State(initialValue: attempt.shownQuestion?.id ?? SetupQuestion.all.first?.id)
    }

    var body: some View {
        CardScreen {
            SetupWaitingCard()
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
            if !isSignedIn {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Sign in") { setup.change { $0.choosing(.signInFirst) } }
                        .accessibilityIdentifier(ScreenIds.welcomeSignIn)
                }
            }
        }
        .navigationDestination(isPresented: $areAbilitiesShown) { WelcomeAbilitiesView() }
        .onChange(of: shownId) { _, id in
            setup.change { $0.showing(SetupQuestion.find(id: id)) }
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
            Button("Start") { setup.change { $0.showing(shown).choosing(.pickedQuestion) } }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .accessibilityIdentifier(ScreenIds.welcomeStart)
        }
        Button("Help me choose") { setup.change { $0.choosing(.helpMeChoose) } }
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeHelpMeChoose)
        Button("See everything it can do", action: { areAbilitiesShown = true })
            .buttonStyle(QuietButtonStyle())
            .accessibilityIdentifier(ScreenIds.welcomeShowAbilities)
    }
}
