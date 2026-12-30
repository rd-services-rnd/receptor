import ReceptorCore
import SwiftUI
import UIKit

struct RootTabs: View {
    @Environment(AddressModel.self) private var address
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    @Environment(PermissionRequestsModel.self) private var permissionRequests
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.horizontalSizeClass) private var sizeClass
    let notifier: RequestNotifier
    let openAccess: OpenAccessRound
    @State var isWelcomeDeferred: Bool
    @State private var tab: AppTab = .home
    @State private var reviewedAsk: CommandAsk?
    @State private var signIn: SignInPresentation?

    var body: some View {
        layout
        .environment(\.rootLayout, rootLayout)
        .environment(\.openAccess, openAccess)
        .tint(ReceptorPalette.text)
        .onOpenURL { url in
            address.openCallback(url)
            if address.returnRoute != nil {
                isWelcomeDeferred = true
                tab = .home
            }
        }
        .onHomeOpening {
            tab = .home
        }
        .fullScreenCover(isPresented: welcomeBinding) {
            WelcomeFlow(
                onStart: { startSetup($0, at: .connect) },
                onSignIn: { startSetup(nil, at: .signIn) }
            )
        }
        .sheet(item: $signIn) { presentation in
            SignInSheet(pending: presentation.pending) { signIn = nil }
        }
        .sheet(item: $reviewedAsk) { request in
            RequestSheet(request: request)
        }
        .sheet(item: buildBinding(sharedFiles, \.shownRequestId)) { shown in
            FileRequestSheet(requestId: shown.id)
        }
        .sheet(item: buildBinding(permissionRequests, \.shownRequestId)) { shown in
            PermissionRequestSheet(requestId: shown.id)
        }
        .onChange(of: model.pendingSignIn, initial: true) { _, pending in
            if let pending {
                signIn = SignInPresentation(pending: pending)
            }
        }
        .onChange(of: model.pendingAsk?.id, initial: true) { _, id in
            if id != nil {
                reviewedAsk = model.pendingAsk
            }
        }
        .task(id: model.pendingSignIn?.id) {
            guard let pending = model.pendingSignIn else { return }
            let remainingMs = max(0, pending.deadlineMs - model.clock.nowMs())
            try? await Task.sleep(for: .milliseconds(remainingMs))
            model.expireSignInIfNeeded()
        }
        .task(id: model.approvedSignIn?.pendingId) {
            await model.waitForSignInCompletion()
        }
        .task(id: model.pendingAsk?.id) {
            await noticeUnseenRequest()
        }
        .onChange(of: scenePhase) { _, phase in
            handleScenePhase(phase)
        }
        .task(id: scenePhase) {
            guard scenePhase == .active else { return }
            openAccess.runSoon()
            await permissionRequests.refresh()
            await model.recheckRefusals()
            while !Task.isCancelled {
                model.refreshAgents()
                try? await Task.sleep(for: .seconds(30))
            }
        }
        .environment(\.requestNotifier, notifier)
    }

    private var rootLayout: RootLayout {
        RootLayout.find(idiom: UIDevice.current.userInterfaceIdiom, sizeClass: sizeClass)
    }

    @ViewBuilder
    private var layout: some View {
        switch rootLayout {
        case .sidebar:
            RootSidebar(tab: $tab, actions: homeActions)
        case .tabs:
            TabView(selection: $tab) {
                Tab(AppTab.home.title, systemImage: AppTab.home.symbolName, value: AppTab.home) {
                    HomeTab(actions: homeActions)
                }
                Tab(AppTab.abilities.title, systemImage: AppTab.abilities.symbolName, value: AppTab.abilities) {
                    AbilitiesTab()
                }
                Tab(AppTab.activity.title, systemImage: AppTab.activity.symbolName, value: AppTab.activity) {
                    ActivityTab()
                }
            }
            .tabViewStyle(.sidebarAdaptable)
        }
    }

    private func noticeUnseenRequest() async {
        guard let request = model.pendingAsk else {
            notifier.removeRequestNotices()
            return
        }
        guard await hasWaitedUnlessReplaced(ms: RequestNotice.presentGraceMs), model.pendingAsk?.id == request.id else {
            return
        }
        if RequestNotice.shouldPost(isActive: scenePhase == .active, shownAskId: model.shownAskId, requestId: request.id) {
            await notifier.post(RequestNotice.build(request, deviceNoun: DeviceWord.noun))
        }
    }

    private func hasWaitedUnlessReplaced(ms: Int64) async -> Bool {
        do {
            try await Task.sleep(for: .milliseconds(ms))
            return true
        } catch {
            return false
        }
    }

    private func handleScenePhase(_ phase: ScenePhase) {
        if phase == .active {
            model.expireSignInIfNeeded()
            model.checkSignInCompletion()
            sharedFiles.refresh()
        }
        guard let request = model.pendingAsk else {
            return
        }
        if phase == .active {
            reviewedAsk = request
        } else if phase == .background {
            Task { await notifier.post(RequestNotice.build(request, deviceNoun: DeviceWord.noun)) }
        }
    }

    private var homeActions: HomeActions {
        HomeActions(
            showRequest: { reviewedAsk = model.pendingAsk },
            showFileRequest: { sharedFiles.shownRequestId = $0 },
            showPermissionRequest: { permissionRequests.shownRequestId = $0 },
            showAbilities: { tab = .abilities },
            showActivity: { tab = .activity },
            showWelcome: { isWelcomeDeferred = false },
            continueSetup: { address.returnToConnect(model.setupProgress.app) }
        )
    }

    private func startSetup(_ question: SetupQuestion?, at route: HomeRoute) {
        model.startSetup(question)
        address.returnRoute = route
        tab = .home
        isWelcomeDeferred = true
    }

    private func buildBinding<Model: AnyObject>(
        _ model: Model,
        _ shownId: ReferenceWritableKeyPath<Model, String?>
    ) -> Binding<ShownOwnerRequest?> {
        Binding(
            get: { model[keyPath: shownId].map(ShownOwnerRequest.init(id:)) },
            set: { model[keyPath: shownId] = $0?.id }
        )
    }

    private var isWelcomeShown: Bool {
        !model.state.isSetUp && !isWelcomeDeferred
    }

    private var welcomeBinding: Binding<Bool> {
        Binding(
            get: { isWelcomeShown },
            set: { isShown in
                if !isShown {
                    isWelcomeDeferred = true
                }
            }
        )
    }
}

struct ShownOwnerRequest: Identifiable {
    let id: String
}

struct SignInPresentation: Identifiable {
    let pending: PendingAuthorization

    var id: String {
        pending.id
    }
}
