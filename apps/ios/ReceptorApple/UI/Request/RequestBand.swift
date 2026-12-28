import SwiftUI

struct RequestBand: View {
    let text: String

    var body: some View {
        HStack(spacing: Dimens.labelGap) {
            Rectangle()
                .fill(ReceptorPalette.ask)
                .frame(width: Dimens.bandWidth)
                .frame(minHeight: Dimens.bandHeight)
            Text(text.uppercased())
                .font(ReceptorType.band)
                .tracking(ReceptorType.bandTracking)
                .foregroundStyle(ReceptorPalette.ask)
        }
        .fixedSize(horizontal: false, vertical: true)
        .accessibilityElement(children: .combine)
    }
}
