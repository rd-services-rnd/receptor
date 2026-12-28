import ReceptorCore
import SwiftUI

struct SignInSheet: View {
    @Environment(OwnerModel.self) private var model
    let pending: PendingAuthorization
    let onClose: () -> Void
    @State private var stage: SignInStage = .match

    var body: some View {
        NavigationStack {
            content
                .toolbarTitleDisplayMode(.inline)
        }
        .tint(ReceptorPalette.text)
        .interactiveDismissDisabled()
        .presentationDetents([.large])
    }

    @ViewBuilder
    private var content: some View {
        switch stage {
        case .match where isLive:
            SignInMatchView(pending: pending, onMatch: { stage = .access }, onMismatch: mismatch, onDecline: decline)
        case .access where isLive:
            SignInAccessView(pending: pending, onApproved: approved, onDecline: decline)
        case .approved(let result) where model.redeemedSignIn == pending.id:
            SignInConnectedView(result: result, onDone: onClose)
        case .approved where model.unfinishedSignIn == pending.id:
            endedView(
                title: UnfinishedSignInText.title,
                line: UnfinishedSignInText.line,
                identifier: ScreenIds.signInUnfinished
            )
        case .approved:
            VStack(spacing: Dimens.itemGap) {
                ProgressView()
                Text(model.approvedSignIn?.app?.waiting ?? ConnectApp.other.waiting)
                Button("Close", action: onClose)
            }
        case .mismatch:
            endedView(
                title: "That number didn’t match",
                line: "Nothing was connected.",
                identifier: ScreenIds.signInMismatch
            )
        case .match, .access:
            endedView(
                title: "This sign-in has ended",
                line: "Nothing was connected.",
                identifier: ScreenIds.signInEnded
            )
        }
    }

    private func approved(_ result: SignInResult) {
        if let app = model.approvedSignIn?.app, model.pairingApp == app {
            onClose()
        } else {
            stage = .approved(result)
        }
    }

    private var isLive: Bool {
        model.pendingSignIn?.id == pending.id
    }

    private func mismatch() {
        model.declineSignIn(id: pending.id)
        stage = .mismatch
    }

    private func decline() {
        model.declineSignIn(id: pending.id)
        onClose()
    }

    private func endedView(title: String, line: String, identifier: String) -> some View {
        VStack(spacing: Dimens.section) {
            ContentUnavailableView(title, systemImage: "nosign", description: Text(line))
            Button("Close", action: onClose)
                .buttonStyle(CapsuleButtonStyle(kind: .tonal))
                .padding(.horizontal, Dimens.inset)
        }
        .background(ReceptorPalette.bg)
        .screenId(identifier)
    }
}
