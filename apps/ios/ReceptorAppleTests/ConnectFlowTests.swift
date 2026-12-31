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
        let approval = ApprovedSignIn(pendingId: "pending", connectionId: "new", grant: "grant", app: .claude, approvedAtMs: 1)
        let connection = Connection(id: "new", clientId: "client", clientName: "Claude", redirectUri: "https://example.org",
                                    grant: "grant", createdAt: 1, lastUsedAt: 1)
        let older = Connection(id: "old", clientId: "client", clientName: "Claude", redirectUri: "https://example.org",
                               grant: "old", createdAt: 1, lastUsedAt: 1, signedInAt: 2)
        #expect(!approval.isComplete(nil))
        #expect(!approval.isComplete(older))
        #expect(!approval.isComplete(connection))
        let reconnect = ApprovedSignIn(pendingId: "pending", connectionId: "old", grant: "staged", app: .claude, approvedAtMs: 1)
        #expect(!reconnect.isComplete(older))
        let store = InMemoryOAuthStore()
        store.saveConnection(connection)
        store.markSignedIn(id: connection.id, atMs: 2)
        #expect(approval.isComplete(store.findConnection(id: connection.id)))
    }
}
