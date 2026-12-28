import SwiftUI

struct ChevronButton<Label: View>: View {
    var isOpen = false
    let action: () -> Void
    @ViewBuilder let label: () -> Label

    var body: some View {
        Button(action: action) {
            HStack {
                label()
                Spacer(minLength: Dimens.labelGap)
                Image(systemName: "chevron.right")
                    .font(ReceptorType.second.weight(.semibold))
                    .foregroundStyle(ReceptorPalette.chevron)
                    .rotationEffect(.degrees(isOpen ? 90 : 0))
                    .accessibilityHidden(true)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
