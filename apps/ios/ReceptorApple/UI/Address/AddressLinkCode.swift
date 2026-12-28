import ReceptorCore
import SwiftUI

struct AddressLinkCode: View {
    let state: LinkCodeState
    let linkPage: String
    let isDisabled: Bool
    let onAsk: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            Text(AddressText.linkSteps(linkPage))
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text)
            answer
            Button(AddressText.getCode, action: onAsk)
                .buttonStyle(CapsuleButtonStyle(kind: .tonal))
                .disabled(isDisabled || state == .asking)
                .accessibilityIdentifier(ScreenIds.addressGetCode)
        }
        .padding(.vertical, Dimens.labelGap)
    }

    @ViewBuilder
    private var answer: some View {
        switch state {
        case .none:
            EmptyView()
        case .asking:
            HStack(spacing: Dimens.itemGap) {
                ProgressView()
                Text(AddressText.asking)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        case .answered(let code, let answeredAtMs):
            answered(code, answeredAtMs: answeredAtMs)
        }
    }

    @ViewBuilder
    private func answered(_ code: GatewayLinkCode, answeredAtMs: Int64) -> some View {
        switch code {
        case .issued(let issued):
            TimelineView(.periodic(from: .now, by: 1)) { _ in
                if issued.isBeforeExpiry(answeredAtMs: answeredAtMs, nowMs: TimeText.nowMs()) {
                    CodeText(value: issued.code)
                        .accessibilityIdentifier(ScreenIds.addressCode)
                    quiet(AddressText.codeExpires(TimeText.buildClock(issued.toExpiresAtMs(answeredAtMs: answeredAtMs))))
                } else {
                    quiet(AddressText.codeExpired)
                }
            }
        case .gatewayOff:
            quiet(AddressText.gatewayOff)
        case .refused:
            quiet(AddressText.unknownPhone)
        case .failed:
            quiet(AddressText.codeFailed)
        }
    }

    private func quiet(_ text: String) -> some View {
        Text(text)
            .font(ReceptorType.second)
            .foregroundStyle(ReceptorPalette.text2)
    }
}
