import SwiftUI

struct BrandTitle: ToolbarContent {
    let title: String

    var body: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            HStack(spacing: Dimens.labelGap) {
                ReceptorMark()
                Text(title)
                    .font(ReceptorType.brand)
                    .foregroundStyle(ReceptorPalette.text)
            }
            .fixedSize()
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
        }
        .sharedBackgroundVisibility(.hidden)
    }
}

extension View {
    func brandTitle(_ title: String) -> some View {
        navigationTitle(title)
            .toolbarTitleDisplayMode(.inline)
            .toolbar(removing: .title)
            .toolbar { BrandTitle(title: title) }
    }
}
