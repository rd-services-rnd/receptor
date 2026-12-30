import ReceptorCore
import SwiftUI

extension EnvironmentValues {
    @Entry var aiAppExit: AiAppExit?
}

@MainActor
struct AiAppExit {
    let askNotices: @MainActor () async -> Void

    func leave(_ open: @MainActor () -> Void) async {
        await askNotices()
        open()
    }
}

struct AiAppLinkButton: View {
    @Environment(\.openURL) private var openURL
    @Environment(\.aiAppExit) private var exit
    let link: ConnectLink
    var identifier = ScreenIds.connectOpenLink
    var copying: String?
    @State private var isLeaving = false

    var body: some View {
        Button(link.title) {
            guard !isLeaving else { return }
            isLeaving = true
            Task {
                await leave()
                isLeaving = false
            }
        }
        .accessibilityIdentifier(identifier)
    }

    private func leave() async {
        if let copying {
            UIPasteboard.general.string = copying
        }
        guard let exit else {
            openURL(link.url)
            return
        }
        await exit.leave { openURL(link.url) }
    }
}
