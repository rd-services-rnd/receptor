import ReceptorCore
import SwiftUI

struct ConnectView: View {
    @Environment(SharingConsent.self) private var consent
    @Environment(AddressModel.self) private var hosted
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var reconnectingId: String?
    @State private var wait: ConnectWait?
    @State private var completed: SignInResult?
    @State private var hasLoaded = false
    @State private var isAlreadyAdded = false

    var body: some View {
        Group {
            if consent.choice != .allow {
                SharingConsentView(isConnecting: true)
            } else if let completed {
                SignInConnectedView(result: completed) {
                    leave()
                }
            } else if !hasLoaded {
                ProgressView()
            } else if case .ready(let url, true, _) = hosted.progress {
                steps(url)
            } else {
                AddressView(isConnecting: true, selected: wait?.app)
            }
        }
        .navigationTitle("Connect an agent")
        .toolbarTitleDisplayMode(.inline)
        .task {
            await hosted.refresh()
            if !hasLoaded {
                let returned = hosted.takeReturnApp()
                if let id = reconnectingId, let agent = model.findAgent(id) {
                    startWaiting(for: ConnectApp.find(clientName: agent.clientName))
                } else if let returned {
                    startWaiting(for: returned)
                }
                isAlreadyAdded = reconnectingId != nil
            }
            hasLoaded = true
        }
        .onChange(of: model.redeemedSignIn) { endWaitIfFinished() }
        .screenId(ScreenIds.connect)
    }

    private func startWaiting(for app: ConnectApp) {
        wait = ConnectWait(app: app, earlierSignInId: model.redeemedSignIn)
    }

    private func endWaitIfFinished() {
        switch wait?.decide(finished: model.finishedSignIn) {
        case .waiting, nil: break
        case .showConnected: showConnected()
        case .leave: leave()
        }
    }

    private var canChangeApp: Bool {
        wait != nil && reconnectingId == nil
    }

    private func leave() {
        completed = nil
        wait = nil
        dismiss()
    }

    private func showConnected() {
        guard let approval = model.approvedSignIn, let agent = model.findAgent(approval.connectionId),
              let mode = ModeOption.find(agent.access.record.view) else { return }
        completed = SignInResult(name: agent.name, mode: mode, abilities: AbilityGroup.sort(agent.access.abilities))
    }

    private func steps(_ url: String) -> some View {
        List {
            if let app = wait?.app {
                instructions(app, url: url)
                waiting(app)
            } else {
                chooser(url)
            }
        }
        .receptorList(startsWith: wait == nil ? .card : .bareRow)
        .navigationBarBackButtonHidden(canChangeApp)
        .toolbar {
            if canChangeApp {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Back", systemImage: "chevron.backward") { wait = nil }
                        .accessibilityIdentifier(ScreenIds.connectBack)
                }
            }
        }
        .onAppear {
            model.setPairingApp(wait?.app, reconnecting: reconnectingId)
            endWaitIfFinished()
        }
        .onChange(of: wait?.app) { _, next in
            isAlreadyAdded = reconnectingId != nil
            model.setPairingApp(next, reconnecting: reconnectingId)
        }
        .onDisappear { model.setPairingApp(nil) }
    }

    @ViewBuilder
    private func chooser(_ url: String) -> some View {
        Section {
            CodeText(value: url)
                .accessibilityIdentifier(ScreenIds.connectAddress)
        } header: {
            SectionTitle(title: AddressText.title)
        }
        Section {
            ForEach(ConnectApp.allCases) { app in
                ChevronButton(action: { startWaiting(for: app) }) {
                    Text(app.label)
                        .foregroundStyle(ReceptorPalette.text)
                }
                .accessibilityIdentifier(ScreenIds.connectApp(app.rawValue))
            }
        } header: {
            SectionTitle(title: "Which app?")
        }
    }

    @ViewBuilder
    private func instructions(_ app: ConnectApp, url: String) -> some View {
        Section {
            Picker("Steps", selection: $isAlreadyAdded) {
                Text("First time").tag(false)
                Text("Already added").tag(true)
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .accessibilityIdentifier(ScreenIds.connectHistory)
            .bareRow()
        }
        let addLink = isAlreadyAdded ? nil : app.buildAddLink(address: url)
        Section {
            if isAlreadyAdded {
                ConnectReconnectSteps(app: app, url: url)
            } else if let addLink {
                ConnectLinkRow(link: addLink)
            } else {
                ConnectFirstSteps(app: app, url: url)
            }
        } header: {
            stepsHeader(app)
                .sectionTitleInsets()
        }
        if addLink != nil {
            Section {
                ConnectFirstSteps(app: app, url: url)
            } header: {
                if let heading = app.steps.heading {
                    SectionTitle(title: heading)
                }
            }
        }
    }

    @ViewBuilder
    private func stepsHeader(_ app: ConnectApp) -> some View {
        let title = SectionTitle(title: isAlreadyAdded ? app.label : app.heading)
        if canChangeApp {
            ViewThatFits(in: .horizontal) {
                HStack {
                    title
                    changeAppButton
                }
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    title
                    changeAppButton
                }
            }
        } else {
            title
        }
    }

    private var changeAppButton: some View {
        Button("Change app") { wait = nil }
            .textCase(nil)
    }

    @ViewBuilder
    private func waiting(_ app: ConnectApp) -> some View {
        if model.isUnfinished(for: app) {
            Section {
                IconRow(
                    symbolName: "exclamationmark.triangle",
                    title: UnfinishedSignInText.title,
                    detail: UnfinishedSignInText.line
                )
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier(ScreenIds.connectUnfinished)
            }
        }
        if hosted.canPair {
            Section {
                MarkBeside {
                    ProgressView()
                } content: {
                    TwoLineText(title: app.waiting, detail: "Come back to Receptor when you’ve finished.")
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier(ScreenIds.connectWaiting)
            }
        } else if hosted.isPaused {
            Text(AddressText.paused)
        } else if case .ready(_, _, let problem?) = hosted.progress {
            ProofErrorRow(message: problem)
        } else {
            ProgressView()
        }
    }
}
