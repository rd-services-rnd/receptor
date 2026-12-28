import SwiftUI

struct ScreenHeading: View {
    let title: String

    var body: some View {
        Text(title)
            .font(ReceptorType.screenTitle)
            .foregroundStyle(ReceptorPalette.text)
            .accessibilityAddTraits(.isHeader)
    }
}

extension View {
    func titledByHeading(_ title: String) -> some View {
        navigationTitle(title)
            .toolbarTitleDisplayMode(.inline)
            .toolbar(removing: .title)
    }
}
