import SwiftUI

struct OpeningRowStyle: DisclosureGroupStyle {
    func makeBody(configuration: Configuration) -> some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            ChevronButton(isOpen: configuration.isExpanded, action: { toggle(configuration) }) {
                configuration.label
            }
            .accessibilityValue(configuration.isExpanded ? "Expanded" : "Collapsed")
            if configuration.isExpanded {
                configuration.content
            }
        }
    }

    private func toggle(_ configuration: Configuration) {
        withAnimation { configuration.isExpanded.toggle() }
    }
}

extension DisclosureGroupStyle where Self == OpeningRowStyle {
    static var openingRow: OpeningRowStyle { OpeningRowStyle() }
}
