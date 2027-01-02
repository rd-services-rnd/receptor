import SwiftUI

struct ModeChoiceRows: View {
    let selected: ModeOption?
    let onChoose: (ModeOption) -> Void

    var body: some View {
        ForEach(ModeOption.allCases) { option in
            row(option)
        }
    }

    private func row(_ option: ModeOption) -> some View {
        Button { onChoose(option) } label: {
            HStack(spacing: Dimens.itemGap) {
                IconRow(symbolName: option.symbolName, title: option.label, detail: option.line)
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
