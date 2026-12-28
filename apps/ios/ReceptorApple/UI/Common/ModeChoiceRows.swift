import SwiftUI

struct ModeChoiceRows: View {
    let selected: ModeOption?
    var canAskToChange = false
    let onChoose: (ModeOption) -> Void
    @State private var isMoreShown = false

    var body: some View {
        ForEach(ModeOption.shownFirst) { option in
            row(option)
        }
        ChevronButton(isOpen: isMoreOpen, action: { withAnimation { isMoreShown.toggle() } }) {
            Text("More modes")
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text)
        }
        .accessibilityValue(isMoreOpen ? "Expanded" : "Collapsed")
        if isMoreOpen {
            ForEach(ModeOption.more) { option in
                row(option)
            }
        }
    }

    private var isMoreOpen: Bool {
        isMoreShown || selected.map(ModeOption.more.contains) == true
    }

    private func row(_ option: ModeOption) -> some View {
        Button { onChoose(option) } label: {
            HStack(spacing: Dimens.itemGap) {
                IconRow(symbolName: option.symbolName, title: option.label, detail: option.buildOffer(canAskToChange: canAskToChange))
                Spacer()
                if option == selected {
                    Image(systemName: "checkmark")
                        .foregroundStyle(ReceptorPalette.text)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(option == selected ? .isSelected : [])
    }
}
