import SwiftUI

struct EndedPage: View {
    let symbolName: String
    let title: String
    var line: String?
    var background = ReceptorPalette.bg
    var closeId: String?
    let onClose: () -> Void

    var body: some View {
        NoticePage(symbolName: symbolName, title: title, line: line, background: background) {
            PageActionsAtLargeText { actions }
        }
        .actionsAtStandardText(background: background) { actions }
    }

    @ViewBuilder
    private var actions: some View {
        Button("Close", action: onClose)
            .buttonStyle(CapsuleButtonStyle(kind: .tonal))
            .accessibilityIdentifier(closeId ?? "")
    }
}
