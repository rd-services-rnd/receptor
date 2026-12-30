import ReceptorCore
import SwiftUI

struct NoticesOfferView: View {
    @Environment(OwnerProblems.self) private var problems
    @Environment(\.requestNotifier) private var notifier
    let app: ConnectApp
    let onAnswer: () -> Void
    @State private var isAsking = false

    var body: some View {
        NoticePage(symbolName: "bell", title: "Turn on notifications", line: app.noticesLine) {
            PageActionsAtLargeText { actions }
        }
        .actionsAtStandardText { actions }
        .screenId(ScreenIds.connectNotices)
    }

    @ViewBuilder
    private var actions: some View {
        Button("Turn on", action: turnOn)
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .disabled(isAsking)
            .accessibilityIdentifier(ScreenIds.connectNoticesOn)
        Button("Not now", action: onAnswer)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .disabled(isAsking)
            .accessibilityIdentifier(ScreenIds.connectNoticesLater)
    }

    private func turnOn() {
        isAsking = true
        Task {
            await problems.turnOnNotices(with: notifier)
            onAnswer()
        }
    }
}
