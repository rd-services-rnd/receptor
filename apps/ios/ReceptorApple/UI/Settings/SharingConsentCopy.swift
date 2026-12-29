@MainActor
enum SharingConsentCopy {
    static let access = "Receptor lets AI agents you connect see and use parts of this \(DeviceWord.noun)."
    static let nothingYet = "Nothing is shared until you choose."
    static let sharing = "What they read goes to the AI service you connect."
    static let agreement = "By continuing you agree to the Terms and Privacy Policy."
    static let accept = "Continue"
    static let saveFailure = "Couldn’t save your choice."
}
