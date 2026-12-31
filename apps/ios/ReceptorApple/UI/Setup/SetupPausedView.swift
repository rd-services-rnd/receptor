import SwiftUI

struct SetupPausedView: View {
    @Environment(OwnerModel.self) private var model
    @State private var message: String?
    @State private var isAsking = false

    var body: some View {
        NoticePage(
            symbolName: "pause.circle",
            title: "Receptor is paused",
            line: "AI apps can’t reach this \(DeviceWord.model) until you resume."
        ) {
            PageActionsAtLargeText { actions }
        }
        .actionsAtStandardText { actions }
    }

    @ViewBuilder
    private var actions: some View {
        ProofErrorAboveAction(message: message, identifier: ScreenIds.setupPausedProblem)
        Button(action: resume) {
            ProofLabel(verb: "Resume", biometry: model.biometry)
        }
        .buttonStyle(CapsuleButtonStyle(kind: .ink))
        .disabled(isAsking)
        .accessibilityIdentifier(ScreenIds.setupResume)
    }

    private func resume() {
        message = nil
        isAsking = true
        Task {
            message = ProofMessage.find(await model.resumeEverything(), biometry: model.biometry)
            isAsking = false
        }
    }
}
