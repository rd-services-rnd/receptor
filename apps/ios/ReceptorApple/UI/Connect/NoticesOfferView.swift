import ReceptorCore
import SwiftUI

struct NoticesOfferView: View {
    @Environment(OwnerProblems.self) private var problems
    @Environment(\.requestNotifier) private var notifier
    @Environment(\.openURL) private var openURL
    let app: ConnectApp
    @State private var isAsking = false

    var body: some View {
        NoticePage(symbolName: "bell", title: "Turn on notifications", line: app.noticesLine, scene: AlertScene.draw) {
            PageActionsAtLargeText { actions }
        }
        .actionsAtStandardText { actions }
        .screenId(ScreenIds.connectNotices)
    }

    @ViewBuilder
    private var actions: some View {
        Button(isRefused ? "Open Settings" : "Turn on", action: turnOn)
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .disabled(isAsking)
            .accessibilityIdentifier(ScreenIds.connectNoticesOn)
        Button("Not now", action: problems.answerNoticesOffer)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .disabled(isAsking)
            .accessibilityIdentifier(ScreenIds.connectNoticesLater)
    }

    private var isRefused: Bool {
        problems.noticePermission == .refused
    }

    private func turnOn() {
        guard !isRefused else {
            SystemSettings.open(.notifications, with: openURL)
            problems.answerNoticesOffer()
            return
        }
        isAsking = true
        Task { await problems.turnOnNotices(with: notifier) }
    }
}
