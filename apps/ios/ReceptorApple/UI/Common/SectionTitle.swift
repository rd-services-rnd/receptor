import SwiftUI

struct SectionTitle: View {
    let title: String
    var link: SectionLink?
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        let layout = textSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Dimens.labelGap))
            : AnyLayout(HStackLayout())
        layout {
            Text(title)
                .font(ReceptorType.sectionTitle)
                .foregroundStyle(ReceptorPalette.text)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let link {
                SectionLinkButton(link: link)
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
