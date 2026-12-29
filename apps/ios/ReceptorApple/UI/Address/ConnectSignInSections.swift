import ReceptorCore
import SwiftUI

struct ConnectSignInSections: View {
    let app: ConnectApp?

    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                ScreenHeading(title: app?.signInHeading ?? AddressText.signInHeading)
                Text(AddressText.accountUse)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            }
            .bareRow()
        }
        Section {
            IconRow(symbolName: "eye", title: SharingConsentCopy.access, detail: SharingConsentCopy.nothingYet)
            IconRow(symbolName: "arrow.up.right", title: SharingConsentCopy.sharing, detail: AddressText.passesThrough)
        }
        Section {
            AddressDisclosure()
                .bareRow()
        }
    }
}

struct ConnectSignInAction: View {
    @Environment(SharingConsent.self) private var consent
    let problem: String?
    let isDisabled: Bool
    let onContinue: () -> Void

    var body: some View {
        ProofErrorAboveAction(
            message: consent.saveFailed ? SharingConsentCopy.saveFailure : problem,
            identifier: ScreenIds.addressProblem
        )
        Text(SharingConsentCopy.agreement)
            .font(ReceptorType.second)
            .foregroundStyle(ReceptorPalette.text2)
            .multilineTextAlignment(.center)
        LegalLinks()
        Button(SharingConsentCopy.accept, action: agreeAndContinue)
            .buttonStyle(CapsuleButtonStyle(kind: .ink))
            .disabled(isDisabled)
            .accessibilityIdentifier(ScreenIds.addressSignIn)
    }

    private func agreeAndContinue() {
        consent.save(.allow)
        guard !consent.saveFailed else {
            return
        }
        onContinue()
    }
}
