import ReceptorCore
import SwiftUI

struct ConnectLinkRow: View {
    let link: ConnectLink

    var body: some View {
        AiAppLinkButton(link: link)
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .padding(.vertical, Dimens.labelGap)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
    }
}
