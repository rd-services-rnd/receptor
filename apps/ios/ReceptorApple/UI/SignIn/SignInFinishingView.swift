import SwiftUI

struct SignInFinishingView: View {
    @Environment(OwnerModel.self) private var model
    let onClose: () -> Void

    var body: some View {
        EndedPage(
            symbolName: "arrow.uturn.backward",
            title: "Go back to your browser",
            line: "\(model.finishingAgent?.name ?? "Your AI app") finishes connecting there.",
            onClose: onClose
        )
        .screenId(ScreenIds.signInFinishing)
    }
}
