import ReceptorCore
import SwiftUI

struct ConnectStepsView: View {
    @Environment(AddressModel.self) private var hosted
    @Environment(OwnerModel.self) private var model
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    let app: ConnectApp
    let url: String
    let reconnectingId: String?
    let isFinishing: Bool
    let onClose: () -> Void
    let onAppear: () -> Void
    @State private var isAlreadyAdded: Bool
    @State private var isOnComputer = false
    @State private var hasLeft = false

    init(
        app: ConnectApp,
        url: String,
        reconnectingId: String?,
        isFinishing: Bool,
        onClose: @escaping () -> Void,
        onAppear: @escaping () -> Void
    ) {
        self.app = app
        self.url = url
        self.reconnectingId = reconnectingId
        self.isFinishing = isFinishing
        self.onClose = onClose
        self.onAppear = onAppear
        _isAlreadyAdded = State(initialValue: reconnectingId != nil)
    }

    var body: some View {
        ZStack {
            if isFinishing {
                SignInFinishingView(onClose: onClose)
            } else {
                steps
            }
        }
        .onAppear {
            model.setPairingApp(app, reconnecting: reconnectingId)
            onAppear()
        }
        .onDisappear { model.setPairingApp(nil) }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { hasLeft = true }
        }
        .onChange(of: model.pendingSignIn == nil) { _, hasEnded in
            if hasEnded { hasLeft = false }
        }
    }

    private var steps: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ScreenHeading(title: isAlreadyAdded ? app.reconnectHeading : app.heading)
                    if let intro {
                        Text(intro)
                            .font(ReceptorType.body)
                            .foregroundStyle(ReceptorPalette.text)
                    }
                }
                .bareRow()
            }
            Section {
                if isAlreadyAdded {
                    ConnectReconnectSteps(app: app, url: url)
                } else {
                    ConnectFirstSteps(app: app, url: url, link: shownLink)
                }
            }
            waiting
            Section {
                ChevronButton(action: { isAlreadyAdded.toggle() }) {
                    Text(isAlreadyAdded ? app.heading : "I’ve already added Receptor")
                        .font(ReceptorType.body)
                        .foregroundStyle(ReceptorPalette.text)
                }
                .accessibilityIdentifier(ScreenIds.connectHistory)
            }
            if addLink != nil {
                ListActionsAtLargeText { actions }
            }
        }
        .receptorList(startsWith: .bareRow)
        .listActionsAtStandardText(isShown: addLink != nil) { actions }
    }

    private var addLink: ConnectLink? {
        isAlreadyAdded ? nil : app.buildAddLink(address: url)
    }

    private var shownLink: ConnectLink? {
        isOnComputer ? nil : addLink
    }

    private var intro: String? {
        isAlreadyAdded ? nil : app.intro
    }

    @ViewBuilder
    private var actions: some View {
        if let shownLink {
            Button(shownLink.title) { openURL(shownLink.url) }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .accessibilityIdentifier(ScreenIds.connectOpenLink)
        }
        Button(isOnComputer ? "I’ll use this \(DeviceWord.noun)" : "I’ll use a computer") { isOnComputer.toggle() }
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.connectComputer)
    }

    @ViewBuilder
    private var waiting: some View {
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
            if hasLeft {
                waitingRow
            }
        } else if hosted.isPaused {
            Text(AddressText.paused)
        } else if case .ready(_, _, let problem?) = hosted.progress {
            ProofErrorRow(message: problem)
        } else {
            ProgressView()
        }
    }

    private var waitingRow: some View {
        Section {
            MarkBeside {
                ProgressView()
            } content: {
                Text(app.waiting)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier(ScreenIds.connectWaiting)
        }
    }
}
