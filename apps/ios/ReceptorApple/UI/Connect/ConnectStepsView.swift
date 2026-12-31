import ReceptorCore
import SwiftUI

struct ConnectStepsView: View {
    @Environment(AddressModel.self) private var hosted
    @Environment(OwnerModel.self) private var model
    @Environment(OwnerProblems.self) private var problems
    @Environment(SetupModel.self) private var setup
    let app: ConnectApp
    let url: String
    let attempt: SetupAttempt
    let isAdded: Bool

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
                ChevronButton(action: { setup.change { $0.switchingHistory(asServerSays: isAdded) } }) {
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
        Button(isOnComputer ? "Use this \(DeviceWord.noun)" : "Use a computer") { setup.change { $0.switchingComputer() } }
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
            if model.isFinishing(for: app) {
                waitingRow
            }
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
