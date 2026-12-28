import SwiftUI

struct ToggleRow<Label: View>: View {
    let isOn: Binding<Bool>
    @ViewBuilder let label: () -> Label

    var body: some View {
        Button {
            isOn.wrappedValue.toggle()
        } label: {
            HStack(spacing: Dimens.itemGap) {
                label()
                Spacer(minLength: 0)
                Toggle("", isOn: isOn)
                    .labelsHidden()
                    .tint(ReceptorPalette.ok)
                    .allowsHitTesting(false)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityRepresentation {
            Toggle(isOn: isOn, label: label)
        }
    }
}
