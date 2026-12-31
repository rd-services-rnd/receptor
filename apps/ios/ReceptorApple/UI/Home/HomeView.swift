import ReceptorCore
import SwiftUI

struct HomeView: View {
    static let recentLimit = 5
    private static let topId = "home.top"

    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    @Environment(PermissionRequestsModel.self) private var permissionRequests
    @Environment(AddressModel.self) private var address
    @Environment(OwnerProblems.self) private var problems
    @Environment(\.rootLayout) private var layout
    let actions: HomeActions
    let open: (HomeRoute) -> Void
    @State private var isPauseChooserShown = false

    var body: some View {
        let nowMs = TimeText.nowMs()
        let access = PhoneAccess.decide(isPaused: model.state.pause.isPaused, trouble: address.trouble)
        List {
            Section {
                StateHeader(nowMs: nowMs, access: access) { isPauseChooserShown = true }
                    .bareRow()
                    .id(Self.topId)
            }
            if case .unreachable(.failing) = access {
                Section {
                    NavigationLink(value: HomeRoute.address) {
                        IconRow(symbolName: "globe", title: AddressText.title)
                    }
                    .accessibilityIdentifier(ScreenIds.homeAddress)
                }
            }
            CardStack { cards(access: access) }
            agentsSection(nowMs: nowMs)
            if model.state.usableDeviceAbilities.contains(.health) {
                HomeHealthSection()
            }
            abilitiesSection
            activitySection(nowMs: nowMs)
        }
        .receptorList(startsWith: .bareRow)
        .scrollsUpOnHomeOpening(to: Self.topId)
        .tabTitle(.home)
        .toolbar {
            if layout == .tabs {
                settingsLink
            }
        }
        .sheet(isPresented: $isPauseChooserShown) {
            PauseChooserSheet()
        }
        .onHomeOpening { isPauseChooserShown = false }
        .onAppear {
            model.refresh()
            sharedFiles.refresh()
        }
        .task(id: model.state) { await permissionRequests.refresh() }
        .screenId(ScreenIds.home)
    }

    @ViewBuilder
    private func cards(access: PhoneAccess) -> some View {
        if access == .unreachable(.notLinked) {
            NotLinkedCard { open(.address) }
        }
        ForEach(model.waitingSignIns.reversed()) {
            WaitingSignInCard(pending: $0.pending, question: model.findSetup(for: $0.pending)?.question)
        }
        if let later = model.setupToContinue {
            SetupCard(attempt: later, onContinue: model.continueSetup)
        }
        if let ask = model.pendingAsk {
            RequestBanner(ask: ask, onReview: actions.showRequest)
        }
        ForEach(sharedFiles.openRequests) { request in
            OwnerRequestBanner(
                title: "\(findName(request.connectionId)) asks for a folder or file",
                symbolName: "questionmark.folder",
                text: request.words.quoted,
                id: ScreenIds.fileRequestBanner,
                reviewId: ScreenIds.fileRequestReview,
                onReview: { actions.showFileRequest(request.id) }
            )
        }
        ForEach(permissionRequests.openRequests) { request in
            OwnerRequestBanner(
                title: "\(findName(request.connectionId)) asks to use \(NameList.build(request.abilities.map(\.label)))",
                symbolName: request.abilities.first?.symbolName ?? AppTab.abilities.symbolName,
                text: request.words.quoted,
                id: ScreenIds.permissionRequestBanner,
                reviewId: ScreenIds.permissionRequestReview,
                onReview: { actions.showPermissionRequest(request.id) }
            )
        }
        ForEach(model.agents.filter { $0.signIn == .signedOut }) { agent in
            SignedOutBanner(agent: agent) { model.connectAgain(agent) }
        }
        ProblemCards(showActivity: actions.showActivity)
        if let result = model.firstQuestion {
            let isNamed = model.isOneOfSeveralApps(result.connectionId)
            ProblemCard(title: result.buildAskLabel(isNamed: isNamed), text: result.askLine, tone: .calm) {
                Button("Show question") { open(.firstQuestion(result)) }
                    .accessibilityIdentifier(ScreenIds.homeFirstQuestion)
                Button("Dismiss") { model.finishQuestion(of: result.connectionId) }
                    .accessibilityIdentifier(ScreenIds.homeDismissQuestion)
            }
        }
        if model.state.isSetUp {
            switch problems.noticePermission {
            case .refused: NoticesOffCard()
            case .notAsked where model.hasAnsweredAnAgent: NoticesOfferCard()
            case .notAsked, .allowed, nil: EmptyView()
            }
        }
        if problems.facts.shouldShowRefreshOff(canTell: model.state.canTellProblems) {
            RefreshOffCard()
        }
    }

    private func findName(_ connectionId: String) -> String {
        model.findAgentName(actor: connectionId) ?? ActivityLine.goneAgentName
    }

    private var settingsLink: some ToolbarContent {
        ToolbarItem(placement: .topBarTrailing) {
            NavigationLink(value: HomeRoute.settings) {
                Image(systemName: "gearshape")
            }
            .accessibilityLabel("Settings")
            .accessibilityIdentifier(ScreenIds.homeSettings)
        }
    }

    private func agentsSection(nowMs: Int64) -> some View {
        Section {
            if model.agents.isEmpty {
                Text(EmptyText.noAgents)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            ForEach(model.agents) { agent in
                NavigationLink(value: HomeRoute.agent(agent.id)) {
                    AgentRow(agent: agent, isPausedEverywhere: model.state.pause.isPaused, nowMs: nowMs)
                }
                .accessibilityIdentifier(ScreenIds.agentRow(agent.id))
            }
            ChevronButton(action: model.chooseAnotherApp) {
                IconRow(symbolName: "plus", title: "Connect an agent")
            }
            .accessibilityIdentifier(ScreenIds.homeConnect)
        } header: {
            SectionTitle(title: "Agents")
        }
    }

    private var abilitiesSection: some View {
        Section {
            ChevronButton(action: actions.showAbilities) {
                Text(sharedSummary)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            }
            .accessibilityIdentifier(ScreenIds.homeAbilities)
        } header: {
            SectionTitle(title: "Shared abilities")
        }
    }

    private var sharedSummary: String {
        let shared = AbilityGroup.sort(model.state.usableDeviceAbilities).map(\.label)
        return shared.isEmpty ? "Nothing shared yet" : NameList.build(shared)
    }

    private func activitySection(nowMs: Int64) -> some View {
        Section {
            if model.activity.isEmpty {
                Text(EmptyText.noActivity)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            ForEach(model.activity.prefix(Self.recentLimit), id: \.seq) { entry in
                NavigationLink(value: ActivityRoute(seq: entry.seq)) {
                    ActivityRow(
                        line: ActivityLine.build(entry, agentName: model.findAgentName(actor: entry.actor)),
                        time: PastDay.buildClockOrDay(entry.ts, nowMs: nowMs)
                    )
                }
            }
        } header: {
            SectionTitle(
                title: "Activity",
                link: SectionLink(title: "See all", id: ScreenIds.homeActivity, action: actions.showActivity)
            )
        }
    }
}
