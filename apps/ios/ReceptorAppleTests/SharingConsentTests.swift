import Foundation
import Testing
import ReceptorCore
@testable import Receptor

@MainActor
struct SharingConsentTests {
    @Test func onlyExplicitConsentEnablesCallsAcrossLaunches() throws {
        let root = URL.temporaryDirectory.appending(path: UUID().uuidString)
        let folder = try StorageFolder.create(in: root)
        let consent = SharingConsent(folder: folder)
        #expect(consent.refusal() != nil)
        consent.save(.deny)
        #expect(SharingConsent(folder: folder).choice == .deny)
        #expect(consent.refusal() != nil)
        consent.save(.allow)
        let reopened = SharingConsent(folder: folder)
        #expect(reopened.choice == .allow)
        #expect(reopened.refusal() == nil)
        consent.save(.deny)
        #expect(consent.refusal() != nil)
        try Data("unknown".utf8).write(to: folder.fileUrl(.sharing))
        #expect(consent.refusal() != nil)
        try FileManager.default.removeItem(at: root)
    }

    @Test func existingAgentIsBlockedBeforeConsentAndAfterWithdrawal() async throws {
        let root = URL.temporaryDirectory.appending(path: UUID().uuidString)
        let consent = SharingConsent(folder: try StorageFolder.create(in: root))
        let store = InMemoryOAuthStore()
        let clock = SystemClock()
        let authority = AuthServer(
            store: store, clock: clock, onPending: { _ in }, gate: { consent.refusal() },
            ids: SystemIds.shared, recordInputFailure: { _ in }, pairing: PairingWindow(clock: clock)
        )
        store.saveConnection(OAuthStoreScenario.buildConnection("id", client: "client", grant: "grant"))
        store.saveToken(OAuthStoreScenario.buildToken(OAuthCrypto.sha256Hex("test"), kind: .access, connection: "id", expiresAt: .max))
        let resource = "https://phone/mcp"
        #expect(await authority.check(accessToken: "test", resource: resource) == nil)
        consent.save(.allow)
        #expect(await authority.check(accessToken: "test", resource: resource) != nil)
        consent.save(.deny)
        #expect(await authority.check(accessToken: "test", resource: resource) == nil)
        try FileManager.default.removeItem(at: root)
    }
}
