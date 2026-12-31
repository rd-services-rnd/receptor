import ReceptorCore
import SwiftUI

struct WaitingSignInCard: View {
    @Environment(OwnerModel.self) private var model
    let pending: PendingAuthorization
    var question: SetupQuestion?
    var isCancelOffered = true

    var body: some View {
        OwnerRequestBanner(
            title: pending.waitingTitle,
            symbolName: "questionmark.circle",
            text: pending.isStartedHere ? "Add this \(DeviceWord.model)" : nil,
            question: question.map { "“\($0.text)”" },
            id: ScreenIds.signInWaiting,
            reviewId: ScreenIds.signInReview,
            cancelId: ScreenIds.signInCancel,
            onReview: { model.shownSignIn = pending },
            onCancel: isCancelOffered ? { model.declineSignIn(id: pending.id) } : nil
        )
    }
}
