import SwiftUI

@MainActor
enum SharingConsentCopy {
    static let access = "Receptor lets AI agents you connect see and use parts of this \(DeviceWord.noun)."
    static let nothingYet = "Nothing is shared until you choose."
    static let sharing = "What they read goes to the AI service you connect."
    static let agreement = LocalizedStringKey("By continuing you agree to the [Terms](\(SettingsLinks.terms.absoluteString)) and [Privacy Policy](\(SettingsLinks.privacyPolicy.absoluteString)).")
    static let accept = "Continue"
    static let saveFailure = "Couldn’t save your choice."
}
