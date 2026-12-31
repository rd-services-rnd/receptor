import ReceptorCore
import SwiftUI

struct SignInSheet: View {
    @Environment(OwnerModel.self) private var model
    let pending: PendingAuthorization
    let onClose: () -> Void
    @State private var stage: SignInStage

    init(pending: PendingAuthorization, onClose: @escaping () -> Void) {
        self.pending = pending
        self.onClose = onClose
        _stage = State(initialValue: pending.isStartedHere ? .access : .match)
    }

    var body: some View {
        NavigationStack {
            content
                .toolbarTitleDisplayMode(.inline)
        }
        .tint(ReceptorPalette.text)
        .presentationDragIndicator(.visible)
        .accessibilityAction(.escape, onClose)
    }

    @ViewBuilder
    private var content: some View {
        let question = model.findSetup(for: pending)?.question
        switch stage {
        case .match where isLive:
            SignInMatchView(pending: pending, onMatch: { stage = .access }, onMismatch: mismatch, onDecline: decline)
        case .access where isLive:
            SignInAccessView(
                pending: pending,
                question: question,
                ask: pending.isStartedHere ? model.phoneAsk : nil,
                onApproved: { stage = .approved($0) },
                onDecline: decline,
                abilities: Set([question?.ability].compactMap(\.self))
            )
        case .approved(let result) where model.redeemedSignIn == pending.id:
            SignInConnectedView(result: result, onDone: onClose)
        case .approved where model.unfinishedSignIn == pending.id:
            endedView(.notFinished)
        case .approved:
            VStack(spacing: Dimens.itemGap) {
                ProgressView()
                Text("Waiting for \(name)")
                if !pending.isStartedHere {
                    Text("Go back to \(name) to finish.")
                        .foregroundStyle(ReceptorPalette.text2)
                }
                Button("Close", action: onClose)
            }
        case .mismatch:
            endedView(.wrongNumber)
        case .match, .access:
            endedView(.ranOut)
        }
    }

    private var name: String {
        pending.facts.clientName
    }

    private var isLive: Bool {
        model.findOpenSignIn(pending.id) != nil
    }

    private func mismatch() {
        stage = .mismatch
        model.declineSignIn(id: pending.id, ending: .wrongNumber)
    }

    private func decline() {
        model.declineSignIn(id: pending.id)
        onClose()
    }

    private func endedView(_ ending: SetupEnding) -> some View {
        let request = SetupRequest.open(id: pending.id, app: .other, name: name, addsThisPhone: pending.isStartedHere)
        return EndedPage(
            symbolName: "nosign",
            title: SetupEndingText.buildTitle(ending, of: request, device: DeviceWord.model, at: .approval),
            line: SetupEndingText.buildLine(of: request, at: .approval),
            onClose: onClose
        )
        .screenId(ScreenIds.signInEnded)
    }
}
