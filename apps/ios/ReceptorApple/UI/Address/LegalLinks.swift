import SwiftUI

struct LegalLinks: View {
    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Dimens.section) { links }
            VStack(spacing: 0) { links }
        }
        .font(ReceptorType.second)
        .foregroundStyle(ReceptorPalette.text)
    }

    @ViewBuilder
    private var links: some View {
        buildLink("Terms", to: SettingsLinks.terms)
        buildLink("Privacy Policy", to: SettingsLinks.privacyPolicy)
    }

    private func buildLink(_ title: String, to page: URL) -> some View {
        Link(destination: page) {
            Text(title)
                .underline()
                .frame(minWidth: Dimens.pillTouch, minHeight: Dimens.pillTouch)
                .contentShape(Rectangle())
        }
    }
}
