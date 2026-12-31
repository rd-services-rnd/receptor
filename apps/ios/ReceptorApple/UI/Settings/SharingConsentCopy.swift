import SwiftUI

@MainActor
enum SharingConsentCopy {
    static let sharing = """
        AI apps you connect can see and use only what you turn on. What they read goes through Receptor’s servers to the company behind the app.
        """
    @MainActor
    static var needed: String {
        "AI apps can’t use this \(DeviceWord.model) until you allow this."
    }

    static let saveFailure = "Couldn’t save your choice."

    static var agreement: AttributedString {
        var sentence = AttributedString("By continuing you agree to the Terms and Privacy Policy.")
        for (name, page) in [("Terms", SettingsLinks.terms), ("Privacy Policy", SettingsLinks.privacyPolicy)] {
            if let words = sentence.range(of: name) {
                sentence[words].link = page
                sentence[words].underlineStyle = .single
            }
        }
        return sentence
    }
}
