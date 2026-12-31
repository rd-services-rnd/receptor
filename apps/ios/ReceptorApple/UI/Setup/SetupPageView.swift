import ReceptorCore
import SwiftUI

struct SetupPageView: View {
    static let title = "Connect your AI app"
    @Environment(SetupModel.self) private var setup
    @Environment(OwnerModel.self) private var model
    @Environment(AddPhoneModel.self) private var addPhone
    let facts: SetupFacts

    var body: some View {
        buildPage(SetupPage.decide(facts))
            .safeAreaInset(edge: .top) { waitingSignIn }
    }

    @ViewBuilder
    private var waitingSignIn: some View {
        let ownId = facts.attempt.request?.id
        if let waiting = model.openSignIns.last(where: { $0.id == ownId }) ?? model.openSignIns.last {
            WaitingSignInCard(pending: waiting.pending, isCancelOffered: waiting.id == ownId || facts.attempt.app == nil)
                .padding(.horizontal, Dimens.inset)
        }
    }

    @ViewBuilder
    private func buildPage(_ page: SetupPage) -> some View {
        if page == .question {
            WelcomeQuestionsView(attempt: facts.attempt, isSignedIn: facts.progress.isLinked)
        } else {
            buildContent(page)
                .titledByHeading(Self.title, isTitleShown: addPhone.isChoosing && setup.isConnecting)
                .toolbar {
                    if facts.canFinishLater {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("Finish later", action: model.finishSetupLater)
                                .accessibilityIdentifier(ScreenIds.setupLater)
                        }
                    }
                }
                .screenId(ScreenIds.connect)
        }
    }

    @ViewBuilder
    private func buildContent(_ page: SetupPage) -> some View {
        if page.canFinishLater, !setup.isLoaded {
            ProgressView()
        } else {
            switch page {
            case .question: EmptyView()
            case .chooseApp: ChooseAppView()
            case .paused: SetupPausedView()
            case .signIn, .link: AddressView(isConnecting: true, selected: facts.attempt.app)
            case .allowSharing: SharingConsentView(isConnecting: true)
            case .offerNotices(let app): NoticesOfferView(app: app)
            case .connect(let app, let url) where app.host != nil && !facts.attempt.isReconnecting:
                AddPhoneGate(app: app, url: url, attempt: facts.attempt)
            case .connect(let app, let url):
                ConnectStepsView(app: app, url: url, attempt: facts.attempt, isAdded: false)
            }
        }
    }
}
