import ReceptorCore
import SwiftUI

struct SetupPageView: View {
    static let title = "Connect your AI app"
    @Environment(SetupModel.self) private var setup
    @Environment(OwnerModel.self) private var model
    let facts: SetupFacts

    var body: some View {
        buildPage(SetupPage.decide(facts))
            .startsWithWaiting(waiting, ending: facts.attempt.currentRequest?.ending)
    }

    private var waiting: SetupWaiting? {
        let ownId = facts.attempt.request?.id
        let shown = model.waitingSignIns.last { $0.id == ownId } ?? model.waitingSignIns.last
        return shown.map { SetupWaiting(pending: $0.pending, isCancelOffered: $0.id == ownId || facts.attempt.app == nil) }
    }

    @ViewBuilder
    private func buildPage(_ page: SetupPage) -> some View {
        if page == .question {
            WelcomeQuestionsView(attempt: facts.attempt, isSignedIn: facts.progress.isLinked)
        } else {
            buildContent(page)
                .titledByHeading(Self.title)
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
