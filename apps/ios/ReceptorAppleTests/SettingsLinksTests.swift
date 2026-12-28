import Testing
@testable import Receptor

struct SettingsLinksTests {
    @Test func legalLinksOpenTheApprovedPages() {
        #expect(SettingsLinks.privacyPolicy.absoluteString == "https://receptor.sh/privacy")
        #expect(SettingsLinks.terms.absoluteString == "https://receptor.sh/terms")
    }

    @Test func deleteAccountOpensTheAccountDeletionPage() {
        #expect(SettingsLinks.deleteAccount?.absoluteString == "https://receptor.sh/account/delete")
    }
}
