import ReceptorCore
import SwiftUI

struct AddPhoneGate: View {
    private struct Moment: Equatable {
        let app: ConnectApp
        let isActive: Bool
    }

    @Environment(AddPhoneModel.self) private var addPhone
    @Environment(\.scenePhase) private var scenePhase
    let app: ConnectApp
    let url: String
    let attempt: SetupAttempt

    var body: some View {
        content
            .task(id: Moment(app: app, isActive: scenePhase == .active)) {
                if scenePhase == .active { await addPhone.check(app) }
            }
    }

    @ViewBuilder
    private var content: some View {
        switch addPhone.step {
        case nil:
            ProgressView("Checking \(app.label)…")
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(ReceptorPalette.bg)
        case .choose(let choice) where attempt.isPickingPhone:
            ReplacePhoneView(choice: choice, attempt: attempt)
        case .choose(let choice):
            AddPhoneView(choice: choice, attempt: attempt)
        case .isHere, .connectAgain:
            buildSteps(isAdded: true)
        case .notAdded, .unsupported:
            buildSteps(isAdded: false)
        case .failed:
            AddPhoneCheckPage(
                app: app,
                title: "We couldn’t check your \(app.label) connection."
            )
        case .unclear:
            AddPhoneCheckPage(
                app: app,
                title: "Choose \(app.label) in Agents",
                line: "\(app.label) is connected more than once. In Agents, choose the one to use with this \(DeviceWord.noun)."
            )
        }
    }

    private func buildSteps(isAdded: Bool) -> some View {
        ConnectStepsView(app: app, url: url, attempt: attempt, isAdded: isAdded)
    }
}

private struct AddPhoneCheckPage: View {
    @Environment(AddPhoneModel.self) private var addPhone
    let app: ConnectApp
    let title: String
    var line: String?

    var body: some View {
        NoticePage(symbolName: "link", title: title, line: line) {
            VStack(spacing: Dimens.labelGap) { actions }
        }
        .screenId(ScreenIds.addPhoneCheck)
    }

    @ViewBuilder
    private var actions: some View {
        Button("Try again") {
            Task { await addPhone.check(app) }
        }
        .buttonStyle(CapsuleButtonStyle(kind: .ink))
        .accessibilityIdentifier(ScreenIds.addPhoneTryAgain)
        if let link = addPhone.buildAgentsLink(for: app) {
            AiAppLinkButton(link: link, identifier: ScreenIds.addPhoneOpenAgents)
                .buttonStyle(CapsuleButtonStyle(kind: .outline))
        }
    }
}
