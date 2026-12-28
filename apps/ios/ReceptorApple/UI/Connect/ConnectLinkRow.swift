import ReceptorCore
import SwiftUI

struct ConnectLinkRow: View {
    @Environment(\.openURL) private var openURL
    let link: ConnectLink

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            Button(link.title) { openURL(link.url) }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .accessibilityIdentifier(ScreenIds.connectOpenLink)
            if let note = link.note {
                Text(note)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        }
        .padding(.vertical, Dimens.labelGap)
        .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
    }
}
