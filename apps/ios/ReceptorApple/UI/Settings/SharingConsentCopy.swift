import SwiftUI

@MainActor
enum SharingConsentCopy {
    static let sharing = """
        Your AI app can use only what you turn on. What it reads is sent to its AI service through Receptor’s servers.
        """
    static let needed = "Allow sharing to connect an AI app."
    static let saveFailure = "Couldn’t save your choice."

    static var agreement: AttributedString {
        SettingsLinks.buildSentence(
            "By continuing you agree to the Terms and Privacy Policy.",
            linking: ["Terms": SettingsLinks.terms, "Privacy Policy": SettingsLinks.privacyPolicy]
        )
    }
}
