import ReceptorCore
import SwiftUI

struct ConnectLinkRow: View {
    @Environment(\.openURL) private var openURL
    let link: ConnectLink

    var body: some View {
        Button(link.title) { openURL(link.url) }
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .accessibilityIdentifier(ScreenIds.connectOpenLink)
            .padding(.vertical, Dimens.labelGap)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
    }
}
