import SwiftUI

struct AddressReadySection: View {
    @Environment(AddressModel.self) private var address
    let url: String
    let isLinked: Bool
    let problem: String?

    var body: some View {
        Section {
            if isLinked, let status = address.wake.address?.linkState.connectionStatus {
                LabeledContent(HostedAddress.deviceName, value: AddressText.connection(status))
            } else {
                Text(verbatim: HostedAddress.deviceName)
            }
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                CodeText(value: url)
                    .accessibilityIdentifier(ScreenIds.addressUrl)
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Dimens.itemGap) { shareButtons }
                    VStack(alignment: .leading, spacing: Dimens.itemGap) { shareButtons }
                }
                if !isLinked {
                    ProofErrorRow(message: AddressText.notLinked)
                } else if let problem {
                    ProofErrorRow(message: problem)
                }
            }
            .padding(.vertical, Dimens.labelGap)
        } footer: {
            Text(AddressText.passesThrough)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        }
    }

    @ViewBuilder
    private var shareButtons: some View {
        CopyButton(value: url, identifier: ScreenIds.addressCopy, title: AddressText.copyAddress)
        if let shared = URL(string: url) {
            ShareLink(item: shared) {
                Label(AddressText.share, systemImage: "square.and.arrow.up")
            }
            .labelStyle(PillLabelStyle())
            .buttonStyle(PillButtonStyle())
            .accessibilityIdentifier(ScreenIds.addressShare)
        }
    }
}
