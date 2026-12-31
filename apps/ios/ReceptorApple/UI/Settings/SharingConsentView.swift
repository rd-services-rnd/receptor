import SwiftUI

struct SharingConsentView: View {
    static let title = "Data sharing with AI"
    @Environment(SharingConsent.self) private var consent
    @Environment(\.dismiss) private var dismiss
    var isConnecting = false

    var body: some View {
        ScrollView {
            VStack(spacing: Dimens.section) {
                SetupWaitingCard()
                ReceptorMark()
                Text(Self.title)
                    .font(ReceptorType.screenTitle)
                    .accessibilityAddTraits(.isHeader)
                Text("Allow the AI apps you connect to receive the data you share?")
                    .font(ReceptorType.body)
                PageActionsAtLargeText { actions }
            }
            .foregroundStyle(ReceptorPalette.text)
            .multilineTextAlignment(.center)
            .padding(Dimens.section)
            .frame(maxWidth: Dimens.readableWidth)
            .frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollBounceBehavior(.basedOnSize)
        .background(ReceptorPalette.bg)
        .moreBelow()
        .actionsAtStandardText { actions }
    }

    @ViewBuilder
    private var actions: some View {
        if consent.saveFailed {
            Text(SharingConsentCopy.saveFailure)
        } else if isConnecting, consent.choice == .deny {
            Text(SharingConsentCopy.needed)
                .accessibilityIdentifier(ScreenIds.setupSharingNeeded)
        }
        Button("Allow") { choose(.allow) }
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
        Button("Don’t allow") { choose(.deny) }
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
    }

    private func choose(_ answer: SharingConsent.Choice) {
        consent.save(answer)
        if !consent.saveFailed && !isConnecting { dismiss() }
    }
}
