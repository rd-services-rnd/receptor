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
        .sectionTitleInsets(verticalPt: link == nil || textSize.isAccessibilitySize ? Dimens.labelGap : 0)
    }
}

extension View {
    func sectionTitleInsets(verticalPt: CGFloat = Dimens.labelGap) -> some View {
        listRowInsets(EdgeInsets(top: verticalPt, leading: Dimens.unit, bottom: verticalPt, trailing: Dimens.unit))
    }
}
