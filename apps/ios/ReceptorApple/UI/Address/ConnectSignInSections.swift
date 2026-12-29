import ReceptorCore
import SwiftUI

struct ConnectSignInSections: View {
    @Environment(SharingConsent.self) private var consent
    let app: ConnectApp?
    let refusal: SignInRefusal?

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
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                AddressDisclosure()
                if let refusal {
                    ProofErrorRow(message: AddressText.signInRefused(refusal))
                }
                if consent.saveFailed {
                    ProofErrorRow(message: SharingConsentCopy.saveFailure)
                }
            }
            .bareRow()
        }
    }
}

struct ConnectSignInAction: View {
    @Environment(SharingConsent.self) private var consent
    let isDisabled: Bool
    let onContinue: () -> Void

    var body: some View {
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
