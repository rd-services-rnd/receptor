import ReceptorCore
import SwiftUI

struct ConnectView: View {
    static let title = "Connect your AI app"
    @Environment(SharingConsent.self) private var consent
    @Environment(AddressModel.self) private var hosted
    @Environment(OwnerModel.self) private var model
    @Environment(AddPhoneModel.self) private var addPhone
    @Environment(OwnerProblems.self) private var problems
    @Environment(\.dismiss) private var dismiss
    var reconnectingId: String?
    var startsWithSignIn = false
    @State private var wait: ConnectWait?
    @State private var completed: SignInResult?
    @State private var hasLoaded = false
    @State private var hasAnsweredNotices = false

    var body: some View {
        content
        .titledByHeading(Self.title, isTitleShown: canChangeApp && addPhone.isChoosing)
        .toolbarVisibility(.hidden, for: .tabBar)
        .navigationBarBackButtonHidden(canChangeApp)
        .toolbar {
            if canChangeApp {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Back", systemImage: "chevron.backward", action: goBack)
                        .accessibilityIdentifier(ScreenIds.connectBack)
                }
            }
        }
        .task {
            await hosted.refresh()
            if problems.noticePermission == nil {
                await problems.check()
            }
            if !hasLoaded {
                let returned = hosted.takeReturnApp()
                if let id = reconnectingId, let agent = model.findAgent(id) {
                    startWaiting(for: ConnectApp.find(clientName: agent.clientName))
                } else if let returned {
                    startWaiting(for: returned)
                }
            }
            hasLoaded = true
        }
        .onChange(of: model.redeemedSignIn) { endWaitIfFinished() }
        .screenId(ScreenIds.connect)
    }

    @ViewBuilder
    private var content: some View {
        if let completed {
            SignInConnectedView(result: completed) {
                leave()
            }
        } else if !hasLoaded {
            ProgressView()
        } else {
            switch page {
            case .chooseApp: chooser
            case .signIn: AddressView(isConnecting: true, selected: wait?.app)
            case .allowSharing: SharingConsentView(isConnecting: true)
            case .offerNotices(let app): NoticesOfferView(app: app) { hasAnsweredNotices = true }
            case .steps(let app, let url) where app.host != nil && reconnectingId == nil:
                AddPhoneGate(app: app, onHere: { completed = $0 }) { isAlreadyAdded in
                    buildSteps(app, url: url, isAlreadyAdded: isAlreadyAdded)
                }
            case .steps(let app, let url):
                buildSteps(app, url: url)
            }
        }
    }

    private var page: ConnectPage {
        .decide(
            progress: hosted.progress,
            app: wait?.app,
            startsWithSignIn: startsWithSignIn,
            isSharingAllowed: consent.choice == .allow,
            areNoticesUndecided: problems.noticePermission == .notAsked && reconnectingId == nil && !hasAnsweredNotices
        )
    }

    private func startWaiting(for app: ConnectApp) {
        wait = ConnectWait(app: app, earlierSignInId: model.redeemedSignIn)
        model.chooseSetupApp(app)
    }

    private func buildSteps(_ app: ConnectApp, url: String, isAlreadyAdded: Bool = false) -> some View {
        ConnectStepsView(
            app: app, url: url, reconnectingId: reconnectingId, isAlreadyAdded: isAlreadyAdded, onAppear: endWaitIfFinished
        )
    }

    private func goBack() {
        if addPhone.isPicking {
            addPhone.isPicking = false
        } else {
            wait = nil
        }
    }

    private func endWaitIfFinished() {
        guard !addPhone.isAdding else { return }
        switch wait?.decide(finished: model.finishedSignIn) {
        case .waiting, nil: break
        case .showConnected: showConnected()
        case .leave: leave()
        }
    }

    private var canChangeApp: Bool {
        wait != nil && reconnectingId == nil && completed == nil
    }

    private func leave() {
        completed = nil
        wait = nil
        dismiss()
    }

    private func showConnected() {
        guard let approval = model.approvedSignIn, let agent = model.findAgent(approval.connectionId),
              let result = SignInResult(agent: agent, question: approval.question) else { return }
        completed = result
    }

    private var chooser: some View {
        List {
            Section {
                ScreenHeading(title: "Which AI app do you use?")
                    .bareRow()
            }
            Section {
                ForEach(ConnectApp.allCases) { app in
                    ChevronButton(action: { startWaiting(for: app) }) {
                        TwoLineText(title: app.label, detail: app.planNote)
                    }
                    .accessibilityIdentifier(ScreenIds.connectApp(app.rawValue))
                }
            }
        }
        .receptorList(startsWith: .bareRow)
    }
}
