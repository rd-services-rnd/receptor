import SwiftUI

struct WelcomeHealthView: View {
    let onAgree: () -> Void
    let onDecline: () -> Void

    var body: some View {
        HealthConsentPage(nextLine: HealthCopy.afterConsentAtWelcome) {
            EmptyView()
        } answers: {
            Button(HealthCopy.accept, action: onAgree)
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .accessibilityIdentifier(ScreenIds.healthContinue)
            Button(HealthCopy.decline, action: onDecline)
                .buttonStyle(CapsuleButtonStyle(kind: .outline))
                .accessibilityIdentifier(ScreenIds.healthNotNow)
        }
        .titledByHeading(HealthCopy.consentTitle)
        .screenId(ScreenIds.welcomeHealth)
    }
}
