import SwiftUI

struct SectionTitle: View {
    let title: String
    var seeAll: (() -> Void)?
    var seeAllId: String?

    var body: some View {
        HStack {
            Text(title)
                .font(ReceptorType.sectionTitle)
                .foregroundStyle(ReceptorPalette.text)
            Spacer()
            if let seeAll {
                Button("See all", action: seeAll)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text2)
                    .accessibilityIdentifier(seeAllId ?? "")
            }
        }
        .textCase(nil)
        .sectionTitleInsets()
    }
}

extension View {
    func sectionTitleInsets() -> some View {
        listRowInsets(EdgeInsets(top: Dimens.labelGap, leading: Dimens.unit, bottom: Dimens.labelGap, trailing: Dimens.unit))
    }
}
