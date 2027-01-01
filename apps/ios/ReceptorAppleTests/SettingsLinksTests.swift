import Foundation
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

    @Test @MainActor func everyNamedPageIsALink() {
        #expect(listLinks(AddressText.disclosure) == ["Privacy Policy": SettingsLinks.privacyPolicy])
        #expect(listLinks(SharingConsentCopy.agreement)
            == ["Terms": SettingsLinks.terms, "Privacy Policy": SettingsLinks.privacyPolicy])
    }

    private func listLinks(_ sentence: AttributedString) -> [String: URL] {
        sentence.runs.reduce(into: [:]) { links, run in
            if let link = run.link { links[String(sentence[run.range].characters)] = link }
        }
    }
}
