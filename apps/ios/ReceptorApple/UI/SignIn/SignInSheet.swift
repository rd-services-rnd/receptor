import ReceptorCore
import SwiftUI

struct SignInSheet: View {
    @Environment(OwnerModel.self) private var model
    @Environment(OwnerProblems.self) private var problems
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
        .interactiveDismissDisabled()
    }

    @ViewBuilder
    private var content: some View {
        switch stage {
        case .match where isLive:
            SignInMatchView(pending: pending, onMatch: { stage = .access }, onMismatch: mismatch, onDecline: decline)
        case .access where isLive:
            SignInAccessView(
                pending: pending,
                question: setup?.question,
                ask: pending.isStartedHere ? model.phoneAsk : nil,
                onApproved: approved,
                onDecline: decline,
                abilities: Set([setup?.question?.ability].compactMap(\.self))
            )
        case .approved(let result) where model.redeemedSignIn == pending.id:
            SignInConnectedView(result: result, onDone: onClose)
        case .approved where model.unfinishedSignIn == pending.id:
            endedView(
                title: approvedApp.unfinished,
                identifier: ScreenIds.signInUnfinished
            )
        case .approved:
            VStack(spacing: Dimens.itemGap) {
                ProgressView()
                Text(approvedApp.waiting)
                Button("Close", action: onClose)
            }
        case .mismatch:
            endedView(
                title: SignInEndedText.mismatchTitle,
                line: SignInEndedText.buildMismatchLine(canTryAgain: isConnecting),
                identifier: ScreenIds.signInMismatch
            )
        case .declined:
            endedView(
                title: SignInEndedText.buildDeclinedTitle(pending.facts.clientName),
                line: SignInEndedText.nothingShared,
                identifier: ScreenIds.signInDeclined
            )
        case .match, .access:
            endedView(
                title: SignInEndedText.endedTitle,
                line: SignInEndedText.nothingConnected,
                identifier: ScreenIds.signInEnded
            )
        }
    }

    private func approved(_ result: SignInResult) {
        if pending.isStartedHere || (setup != nil && model.shownSetup != nil) {
            onClose()
        } else {
            stage = .approved(result)
        }
    }

    private var approvedApp: ConnectApp {
        model.approvedSignIn?.app ?? .other
    }

    private var setup: SetupAttempt? {
        model.findSetup(for: pending)
    }

    private var isLive: Bool {
        model.pendingSignIn?.id == pending.id
    }

    private var isConnecting: Bool {
        model.shownSetup?.app != nil
    }

    private func mismatch() {
        model.declineSignIn(id: pending.id)
        stage = .mismatch
    }

    private func decline() {
        model.declineSignIn(id: pending.id)
        if isConnecting {
            stage = .declined
        } else {
            onClose()
        }
    }

    private var onHome: (() -> Void)? {
        guard isConnecting else {
            return nil
        }
        return {
            onClose()
            problems.openHome()
        }
    }

    private func endedView(title: String, line: String? = nil, identifier: String) -> some View {
        EndedPage(symbolName: "nosign", title: title, line: line, onHome: onHome, onClose: onClose)
            .screenId(identifier)
    }
}
