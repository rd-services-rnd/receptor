import ReceptorCore
import SwiftUI

struct SectionLink {
    let title: String
    let id: String
    let action: () -> Void
}

extension SectionLink {
    static func selectAll(_ offered: [IosAbility], in chosen: Binding<Set<IosAbility>>) -> SectionLink {
        SectionLink(
            title: AbilitySelection.isEverythingOn(offered, in: chosen.wrappedValue) ? "Clear all" : "Select all",
            id: ScreenIds.selectAll
        ) {
            chosen.wrappedValue = AbilitySelection.toggleAll(offered, in: chosen.wrappedValue)
        }
    }
}

struct SectionLinkButton: View {
    let link: SectionLink

    var body: some View {
        Button(action: link.action) {
            Text(link.title)
                .frame(minWidth: Dimens.pillTouch, minHeight: Dimens.pillTouch, alignment: .trailing)
                .padding(.leading, Dimens.itemGap)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .font(ReceptorType.body)
        .foregroundStyle(ReceptorPalette.text2)
        .accessibilityIdentifier(link.id)
    }
}
