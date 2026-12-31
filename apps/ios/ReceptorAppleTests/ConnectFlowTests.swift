import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct ConnectFlowTests {
    @Test func theReturnChoiceBelongsToTheOriginalSignIn() throws {
        let started = try GatewaySignIn.start(verifier: String(repeating: "a", count: 43), nowMs: 1)
        let other = try GatewaySignIn.start(verifier: String(repeating: "b", count: 43), nowMs: 1)
        for destination in [AddressContext.Destination.connect, .settings] {
            let context = AddressContext(destination: destination, verifier: started.verifier)
            let stored = try JSONEncoder().encode(context)
            let restored = try JSONDecoder().decode(AddressContext.self, from: stored)
            #expect(restored.destination == destination)
            #expect(restored.matches(.started(started)))
            #expect(!restored.matches(.started(other)))
            #expect(!restored.matches(.none))
        }
    }

    @Test(arguments: [#"{"connect":{"_0":"claude"}}"#, #"{"connect":{}}"#])
    func aSignInStartedByAnEarlierBuildStillReturnsToSettingUp(destination: String) throws {
        let stored = Data(#"{"destination":\#(destination),"verifier":"v"}"#.utf8)
        #expect(try JSONDecoder().decode(AddressContext.self, from: stored).destination == .connect)
    }

    @Test func sharingIsAgreedOnlyByASignInFromSettingUpThatWorked() throws {
        let verifier = String(repeating: "a", count: GatewaySignIn.verifierLength)
        let grant = try #require(GatewayGrant.find("g1." + String(repeating: "0", count: 64)))
        let account = try #require(GatewayAccount.find("owner@example.com"))
        let granted = GatewaySignIn.granted(GatewaySignIn.Granted(grant: grant, verifier: verifier))
        let setUp = AddressContext(destination: .connect, verifier: verifier)
        #expect(setUp.agreesToSharing(once: granted))
        #expect(!setUp.agreesToSharing(once: .started(GatewaySignIn.Started(verifier: verifier, startedAtMs: 1))))
        #expect(!setUp.agreesToSharing(once: .confirming(
            GatewaySignIn.Confirming(grant: grant, verifier: verifier, account: account, receivedAtMs: 1)
        )))
        #expect(!AddressContext(destination: .settings, verifier: verifier).agreesToSharing(once: granted))
        #expect(!AddressContext(destination: .connect, verifier: "other").agreesToSharing(once: granted))
    }

    @Test func onlyTheSelectedHostedAppEndsTheWait() {
        func request(_ name: String, path: SignInPath = .receptorAddress) -> PendingAuthorization {
            PendingAuthorization(
                id: "pending", clientId: "client", clientName: name, redirectUri: "https://example.org",
                createdAt: 1, match: MatchNumber.build(ids: SystemIds.shared), path: path
            )
        }
        #expect(ConnectApp.claude.matches(request("Claude")))
        #expect(!ConnectApp.claude.matches(request("ChatGPT")))
        #expect(!ConnectApp.claude.matches(request("Claude", path: .thisPhone)))
        #expect(ConnectApp.other.matches(request("Client")))
    }

    @Test func approvalAloneAndOtherConnectionsCannotFinishSignIn() {
        let approval = SetupRequest.Approval(connectionId: "new", grant: "grant", atMs: 1)
        let connection = Connection(id: "new", clientId: "client", clientName: "Claude", redirectUri: "https://example.org",
                                    grant: "grant", createdAt: 1, lastUsedAt: 1)
        let older = Connection(id: "old", clientId: "client", clientName: "Claude", redirectUri: "https://example.org",
                               grant: "old", createdAt: 1, lastUsedAt: 1, signedInAt: 2)
        #expect(!approval.isSignedIn(nil))
        #expect(!approval.isSignedIn(older))
        #expect(!approval.isSignedIn(connection))
        let reconnect = SetupRequest.Approval(connectionId: "old", grant: "staged", atMs: 1)
        #expect(!reconnect.isSignedIn(older))
        let store = InMemoryOAuthStore()
        store.saveConnection(connection)
        store.markSignedIn(id: connection.id, atMs: 2)
        #expect(approval.isSignedIn(store.findConnection(id: connection.id)))
    }
}
