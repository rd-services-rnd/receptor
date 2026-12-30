import ReceptorCore
import SwiftUI

struct AddPhoneGate<Steps: View>: View {
    @Environment(AddPhoneModel.self) private var addPhone
    @Environment(OwnerModel.self) private var model
    let app: ConnectApp
    let onHere: (SignInResult) -> Void
    @ViewBuilder let steps: (_ isAlreadyAdded: Bool) -> Steps

    var body: some View {
        content
            .task(id: app) { await addPhone.check(app) }
    }

    @ViewBuilder
    private var content: some View {
        switch addPhone.step {
        case nil:
            ProgressView("Checking \(app.label)…")
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(ReceptorPalette.bg)
        case .isHere:
            if let result = model.buildFirstQuestion(for: app) {
                ProgressView().onAppear { onHere(result) }
            } else {
                steps(true)
            }
        case .choose(let choice) where addPhone.isPicking:
            ReplacePhoneView(choice: choice)
        case .choose(let choice):
            AddPhoneView(choice: choice)
        case .connectAgain:
            steps(true)
        case .notAdded, .unsupported:
            steps(false)
        case .failed:
            AddPhoneCheckPage(
                app: app,
                title: "We couldn’t check your \(app.label) connection.",
                line: "Check your connection, then try again."
            )
        case .unclear:
            AddPhoneCheckPage(
                app: app,
                title: "Choose \(app.label) in Agents",
                line: "\(app.label) is connected more than once. In Agents, choose the one to use with this \(DeviceWord.noun)."
            )
        }
    }
}

private struct AddPhoneCheckPage: View {
    @Environment(AddPhoneModel.self) private var addPhone
    let app: ConnectApp
    let title: String
    let line: String

    var body: some View {
        NoticePage(symbolName: "link", title: title, line: line) {
            PageActionsAtLargeText { actions }
        }
        .actionsAtStandardText { actions }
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
