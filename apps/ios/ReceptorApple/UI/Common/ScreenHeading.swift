import SwiftUI

struct ScreenHeading: View {
    let title: String

    var body: some View {
        Text(title)
            .font(ReceptorType.screenTitle)
            .foregroundStyle(ReceptorPalette.text)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityAddTraits(.isHeader)
    }
}

extension View {
    func titledByHeading(_ title: String, isTitleShown: Bool = false) -> some View {
        navigationTitle(title)
            .toolbarTitleDisplayMode(.inline)
            .toolbar(removing: isTitleShown ? nil : .title)
    }
}
