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
                .contentShape(TouchArea())
        }
        .buttonStyle(.borderless)
        .font(ReceptorType.body)
        .foregroundStyle(ReceptorPalette.text2)
        .accessibilityIdentifier(link.id)
    }
}

private struct TouchArea: Shape {
    func path(in rect: CGRect) -> Path {
        let missingHeight = max(0, Dimens.touch - rect.height)
        return Path(rect.insetBy(dx: -Dimens.itemGap, dy: -missingHeight / 2))
    }
}
