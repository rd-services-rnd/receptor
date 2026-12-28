import SwiftUI

struct CardScreen<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Dimens.section) {
                content()
            }
            .padding(Dimens.inset)
            .frame(maxWidth: Dimens.readableWidth, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(ReceptorPalette.bg)
        .moreBelow()
    }
}

struct Card<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            content()
        }
        .padding(.horizontal, Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.surface))
    }
}

extension View {
    func cardRow() -> some View {
        padding(.vertical, Dimens.itemGap)
            .frame(maxWidth: .infinity, minHeight: Dimens.row, alignment: .leading)
    }

    func cardTextInset() -> some View {
        padding(.horizontal, Dimens.unit)
    }

    func sheetFitsContent() -> some View {
        presentationSizing(.form.fitted(horizontal: false, vertical: true))
    }
}
