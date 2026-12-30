import ReceptorCore
import SwiftUI

struct ConnectSignInSections: View {
    let app: ConnectApp?
    let hasProblem: Bool

    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: Dimens.itemGap) {
                ScreenHeading(title: app?.signInHeading ?? AddressText.signInHeading)
                Text(SharingConsentCopy.sharing)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
                    .accessibilityIdentifier(ScreenIds.addressSharing)
            }
            .bareRow()
        }
        if !hasProblem {
            Section {
                AddressDisclosure()
                    .bareRow()
            }
        }
    }
}

struct ConnectSignInAction: View {
    @Environment(SharingConsent.self) private var consent
    let problem: String?
    let hasComeBack: Bool
    let isDisabled: Bool
    let onContinue: () -> Void

    var body: some View {
        if problem == nil, hasComeBack {
            Text(AddressText.notSignedInYet)
                .font(ReceptorType.body)
                .foregroundStyle(ReceptorPalette.text)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier(ScreenIds.addressNotSignedIn)
        }
        ProofErrorAboveAction(message: problem, identifier: ScreenIds.addressProblem)
        Text(SharingConsentCopy.agreement)
            .font(ReceptorType.second)
            .foregroundStyle(ReceptorPalette.text2)
            .multilineTextAlignment(.center)
        LegalLinks()
        Button(AddressText.signIn, action: agreeAndContinue)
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
