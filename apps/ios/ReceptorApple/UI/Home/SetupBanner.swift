import SwiftUI

struct SetupBanner: View {
    let onContinue: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            HStack(spacing: Dimens.labelGap) {
                ReceptorMark(size: Dimens.icon)
                Text("Finish setting up")
                    .font(ReceptorType.rowTitle)
                    .foregroundStyle(ReceptorPalette.text)
            }
            Text("Choose what agents can use on this \(DeviceWord.noun).")
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
            Button("Continue", action: onContinue)
                .buttonStyle(PillButtonStyle())
                .accessibilityIdentifier(ScreenIds.homeSetup)
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: Dimens.groupRadius).strokeBorder(ReceptorPalette.edge, lineWidth: Dimens.hairline))
    }
}
