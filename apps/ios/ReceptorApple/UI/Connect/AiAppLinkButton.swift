import ReceptorCore
import SwiftUI

struct AiAppLinkButton: View {
    @Environment(\.openURL) private var openURL
    let link: ConnectLink
    var identifier = ScreenIds.connectOpenLink
    var copying: String?

    var body: some View {
        Button(link.title) {
            if let copying {
                UIPasteboard.general.string = copying
            }
            openURL(link.url)
        }
        .accessibilityIdentifier(identifier)
    }
}
