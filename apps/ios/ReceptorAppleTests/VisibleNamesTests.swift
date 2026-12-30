import ReceptorCore
import SwiftUI
import Testing
@testable import Receptor

@MainActor
struct VisibleNamesTests {
    private static let savedName = "Cla\u{202E}ude\nHome"
    private static let shownName = "Cla⟨U+202E⟩ude⟨U+000A⟩Home"

    @Test func anAgentSavedEarlierIsListedWithItsHiddenCharacters() {
        let connection = OwnerFixture.buildConnection(name: Self.savedName)
        let access = AgentAccess(record: .build(.careful), abilities: [], canAskToChange: false, pause: .on)

        let agent = AgentSummary.build(connection: connection, access: access, signIn: .active)

        #expect(agent.name == Self.shownName)
        #expect(agent.savedName == Self.savedName)
    }

    @Test func aSignInShowsWhatTheAppRegistered() {
        let pending = PendingAuthorization(
            id: "p", clientId: "client", clientName: Self.savedName, redirectUri: "app.example:/back\u{200B}",
            createdAt: 0, match: MatchNumber.build(ids: SystemIds.shared)
        )

        #expect(pending.facts.clientName == Self.shownName)
        #expect(pending.facts.title == "Connect \(Self.shownName)")
        #expect(pending.facts.returnsTo == nil)
        #expect(pending.facts.phoneName == nil)
    }

    @Test func aSignInShowsAnAppsSchemeInsteadOfTheHostItClaims() {
        let cases = [
            ("claude.ai:/callback", "claude.ai://"),
            ("com.evil.app://claude.ai/x", "com.evil.app://"),
            ("https://claude.ai/callback", "claude.ai"),
        ]
        for (address, expected) in cases {
            let pending = PendingAuthorization(
                id: "p", clientId: "client", clientName: "Claude", redirectUri: address,
                createdAt: 0, match: MatchNumber.build(ids: SystemIds.shared)
            )

            #expect(pending.facts.returnsTo == expected)
        }
    }

    @Test func anAgentIsListedByItsSchemeOrByItsNameWhenItsAddressCannotBeRead() {
        let cases = [
            ("claude.ai:/callback", "claude.ai://"),
            ("com.evil.app://claude.ai/x", "com.evil.app://"),
            ("https://claude.ai/callback", "claude.ai"),
            ("https://claude.ai\\@evil.example/x", "Laptop agent"),
        ]
        for (address, expected) in cases {
            let connection = Connection(
                id: "c1", clientId: "client", clientName: "Laptop agent", redirectUri: address, grant: "g", createdAt: 1, lastUsedAt: 2
            )
            let access = AgentAccess(record: .build(.careful), abilities: [], canAskToChange: false, pause: .on)

            #expect(AgentSummary.build(connection: connection, access: access, signIn: .active).clientHost == expected)
        }
    }

    @Test func addingAPhoneShowsBothNames() {
        let pending = PendingAuthorization(
            id: "p", clientId: "client", clientName: "Claude\u{2066}", redirectUri: "https://example.org/back",
            createdAt: 0, match: MatchNumber.build(ids: SystemIds.shared), phoneName: "Pix\u{200B}el"
        )

        #expect(pending.facts.title == "Add Pix⟨U+200B⟩el to Claude⟨U+2066⟩?")
        #expect(pending.facts.phoneName == "Pix⟨U+200B⟩el")
        #expect(pending.facts.returnsTo == "example.org")
    }

    @Test func formattingInANameIsShownAsWritten() throws {
        let name = "**Claude** [site](https://example.org)"
        let shown = try #require(measure(Text("\(name) is connected")))

        #expect(shown == measure(Text(verbatim: "\(name) is connected")))
        #expect(shown != measure(Text(LocalizedStringKey("\(name) is connected" as String))))
    }

    private func measure(_ text: Text) -> CGSize? {
        ImageRenderer(content: text.fixedSize()).uiImage?.size
    }

    @Test func aFaceIdReasonShowsHiddenCharacters() {
        #expect(OwnerReasons.connect(Self.savedName).hasPrefix("Connect \(Self.shownName) to this "))
        #expect(OwnerReasons.share(itemNamed: "a\u{202E}b", with: Self.savedName) == "Share a⟨U+202E⟩b with \(Self.shownName).")
        #expect(OwnerReasons.changes(for: Self.savedName) == "Let \(Self.shownName) ask to make changes.")
        #expect(OwnerReasons.mode(.careful, for: Self.savedName).hasPrefix("Change \(Self.shownName) to "))
        #expect(OwnerReasons.resume(Self.savedName) == "Turn access back on for \(Self.shownName).")
        #expect(OwnerReasons.share([.files], with: Self.savedName).hasSuffix(" with \(Self.shownName)."))
    }
}
