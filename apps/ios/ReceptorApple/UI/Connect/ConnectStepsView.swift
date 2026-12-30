import ReceptorCore
import SwiftUI

struct ConnectStepsView: View {
    @Environment(AddressModel.self) private var hosted
    @Environment(OwnerModel.self) private var model
    @Environment(OwnerProblems.self) private var problems
    @Environment(\.scenePhase) private var scenePhase
    let app: ConnectApp
    let url: String
    let reconnectingId: String?
    let onAppear: () -> Void
    @State private var isAlreadyAdded: Bool
    @State private var isOnComputer = false
    @State private var hasLeft = false

    init(app: ConnectApp, url: String, reconnectingId: String?, isAlreadyAdded: Bool = false, onAppear: @escaping () -> Void) {
        self.app = app
        self.url = url
        self.reconnectingId = reconnectingId
        self.onAppear = onAppear
        _isAlreadyAdded = State(initialValue: isAlreadyAdded || reconnectingId != nil)
    }

    var body: some View {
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
            } footer: {
                if let returnLine {
                    Text(returnLine)
                        .font(ReceptorType.second)
                        .foregroundStyle(ReceptorPalette.text2)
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

    private var addLink: ConnectLink? {
        isAlreadyAdded ? nil : app.buildAddLink(address: url)
    }

    private var shownLink: ConnectLink? {
        isOnComputer ? nil : addLink
    }

    private var returnLine: String? {
        isAlreadyAdded ? nil : app.findReturnLine(isOnComputer: isOnComputer, areNoticesOn: problems.noticePermission == .allowed)
    }

    private var intro: String? {
        isAlreadyAdded ? nil : app.intro
    }

    @ViewBuilder
    private var actions: some View {
        if let shownLink {
            AiAppLinkButton(link: shownLink)
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
        }
        Button(isOnComputer ? "Use this \(DeviceWord.noun)" : "Use a computer") { isOnComputer.toggle() }
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.connectComputer)
    }

    @ViewBuilder
    private var waiting: some View {
        if model.isUnfinished(for: app) {
            Section {
                IconRow(symbolName: "exclamationmark.triangle", title: app.unfinished)
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier(ScreenIds.connectUnfinished)
            }
        }
        if hosted.canPair {
            if hasLeft || model.isFinishing(for: app) {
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
