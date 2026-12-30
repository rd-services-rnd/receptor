import SwiftUI

struct EndedPage: View {
    let symbolName: String
    let title: String
    var line: String?
    var background = ReceptorPalette.bg
    var closeId: String?
    var onHome: (() -> Void)?
    let onClose: () -> Void

    var body: some View {
        NoticePage(symbolName: symbolName, title: title, line: line, background: background) {
            PageActionsAtLargeText { actions }
        }
        .actionsAtStandardText(background: background) { actions }
    }

    @ViewBuilder
    private var actions: some View {
        Button(onHome == nil ? "Close" : "Try again", action: onClose)
            .buttonStyle(CapsuleButtonStyle(kind: onHome == nil ? .tonal : .ink))
            .accessibilityIdentifier(closeId ?? "")
        if let onHome {
            Button("Go to Home", action: onHome)
                .buttonStyle(CapsuleButtonStyle(kind: .outline))
                .accessibilityIdentifier(ScreenIds.signInGoHome)
        }
    }
}
