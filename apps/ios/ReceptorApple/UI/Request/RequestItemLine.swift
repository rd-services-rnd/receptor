import SwiftUI

struct RequestItemLine: View {
    let item: String

    var body: some View {
        Text(verbatim: item)
            .font(ReceptorType.rowTitle)
            .foregroundStyle(ReceptorPalette.text)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityHidden(true)
    }
}
