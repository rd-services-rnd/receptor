import ReceptorCore
import SwiftUI
import UIKit

struct RootTabs: View {
    @Environment(AddressModel.self) private var address
    @Environment(OwnerModel.self) private var model
    @Environment(SetupModel.self) private var setup
    @Environment(SharedFilesModel.self) private var sharedFiles
    @Environment(PermissionRequestsModel.self) private var permissionRequests
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.horizontalSizeClass) private var sizeClass
    let notifier: RequestNotifier
    let openAccess: OpenAccessRound
    @State private var tab: AppTab = .home
    @State private var reviewedAsk: CommandAsk?

    var body: some View {
        @Bindable var model = model
        content
        .environment(\.rootLayout, rootLayout)
        .environment(\.openAccess, openAccess)
        .tint(ReceptorPalette.text)
        .onOpenURL { address.openCallback($0) }
        .onChange(of: address.returnRoute, initial: true) { _, route in
            if route != nil { tab = .home }
        }
        .onChange(of: model.shownSetup != nil, initial: true) { _, isShown in
            if isShown { tab = .home }
        }
        .onChange(of: setup.isConnecting, initial: true) { _, isConnecting in
            model.holdPairing(isConnecting)
        }
        .onHomeOpening {
            model.finishSetupLater()
            tab = .home
        }
        .sheet(item: $model.shownSignIn) { pending in
            SignInSheet(pending: pending) { model.shownSignIn = nil }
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
        .onChange(of: model.pendingAsk?.id, initial: true) { _, id in
            if id != nil {
                reviewedAsk = model.pendingAsk
            }
        }
        .task(id: model.soonestSignInDeadlineMs) {
            await model.waitForSignInDeadline()
        }
        .task(id: SignInWait(id: model.approvedSignIn?.pendingId, isActive: scenePhase == .active)) {
            if scenePhase == .active { await model.waitForSignInCompletion() }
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
                model.checkSignInCompletion()
                try? await Task.sleep(for: .seconds(30))
            }
        }
        .environment(\.requestNotifier, notifier)
    }

    private var rootLayout: RootLayout {
        RootLayout.find(idiom: UIDevice.current.userInterfaceIdiom, sizeClass: sizeClass)
    }

    @ViewBuilder
    private var content: some View {
        if setup.isFirstLaunch {
            HomeTab(actions: homeActions)
        } else {
            layout
        }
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

    private func handleScenePhase(_ phase: ScenePhase) {
        guard phase == .active else {
            return
        }
        model.expireSignIns()
        model.checkSignInCompletion()
        sharedFiles.refresh()
        if let request = model.pendingAsk {
            reviewedAsk = request
        }
    }

    private var homeActions: HomeActions {
        HomeActions(
            showRequest: { reviewedAsk = model.pendingAsk },
            showFileRequest: { sharedFiles.shownRequestId = $0 },
            showPermissionRequest: { permissionRequests.shownRequestId = $0 },
            showAbilities: { tab = .abilities },
            showActivity: { tab = .activity }
        )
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
}

private struct SignInWait: Equatable {
    let id: String?
    let isActive: Bool
}

struct ShownOwnerRequest: Identifiable {
    let id: String
}
