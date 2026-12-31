import ReceptorCore
import SwiftUI

struct ConnectStepsView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(AddressModel.self) private var hosted
    @Environment(SetupModel.self) private var setup
    let app: ConnectApp
    let url: String
    let attempt: SetupAttempt
    let isAdded: Bool

    var body: some View {
        List {
            SetupWaitingSection()
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ScreenHeading(title: isAlreadyAdded ? app.buildReconnectHeading(agentName: reconnectingName) : app.heading)
                    if let intro {
                        Text(intro)
                            .font(ReceptorType.body)
                            .foregroundStyle(ReceptorPalette.text)
                    }
                }
                .bareRow()
            }
            SetupRequestSection(attempt: attempt, place: .steps(startsHere: shownLink != nil))
            if !attempt.isWaitingToFinish { steps }
            trouble
            if !attempt.isWaitingToFinish { history }
            if areActionsShown {
                ListActionsAtLargeText { actions }
            }
        }
        .receptorList(startsWith: .bareRow)
        .listActionsAtStandardText(isShown: areActionsShown) { actions }
    }

    private var steps: some View {
        Section {
            if isAlreadyAdded {
                ConnectReconnectSteps(app: app, url: url, agentName: reconnectingName)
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
    }

    private var history: some View {
        Section {
            ChevronButton(action: { setup.change { $0.switchingHistory(asServerSays: isAdded) } }) {
                Text(isAlreadyAdded ? app.notListedLabel : "I’ve already added Receptor")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            }
            .accessibilityIdentifier(ScreenIds.connectHistory)
        }
    }

    private var areActionsShown: Bool {
        addLink != nil && !attempt.isWaitingToFinish
    }

    private var reconnectingName: String? {
        attempt.reconnectingId.flatMap { model.findAgentName(actor: $0) }
    }

    private var isAlreadyAdded: Bool {
        attempt.isAlreadyAdded(asServerSays: isAdded)
    }

    private var isOnComputer: Bool {
        attempt.isOnComputer
    }

    private var addLink: ConnectLink? {
        isAlreadyAdded ? nil : app.buildAddLink(address: url)
    }

    private var shownLink: ConnectLink? {
        isOnComputer ? nil : addLink
    }

    private var returnLine: String? {
        shownLink == nil ? nil : app.buildFinishLine(isOnComputer: false, agentName: nil)
    }

    private var intro: String? {
        isAlreadyAdded || attempt.isWaitingToFinish ? nil : app.intro
    }

    @ViewBuilder
    private var actions: some View {
        if let shownLink {
            AiAppLinkButton(link: shownLink)
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
        }
        Button(isOnComputer ? "Use this \(DeviceWord.model)" : "Use a computer") { setup.change { $0.switchingComputer() } }
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.connectComputer)
    }

    @ViewBuilder
    private var trouble: some View {
        if !hosted.canPair {
            if case .ready(_, _, let problem?) = hosted.progress {
                ProofErrorRow(message: problem)
            } else {
                ProgressView()
            }
        }
    }
}
