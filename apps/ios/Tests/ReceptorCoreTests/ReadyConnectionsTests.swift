import Testing
@testable import ReceptorCore

@Suite struct ReadyConnectionsTests {
    private let hosted = SetupFixture.buildConnection(signedInAt: SetupFixture.nowMs, path: .receptorAddress)

    private func find(
        _ connection: Connection?, _ ready: ReadyConnections = ReadyConnections(), addsThisPhone: Bool = false
    ) -> SignInProgress {
        ready.findProgress(of: SetupFixture.buildApproval(), connection: connection, addsThisPhone: addsThisPhone)
    }

    @Test func anAppIsConnectedOnlyOnceItHasCollectedItsSignIn() throws {
        var ready = ReadyConnections()
        #expect(find(hosted, ready) == .signedIn)
        #expect(ready.insert(try #require(hosted.hostedRef)))
        #expect(find(hosted, ready) == .connected)
    }

    @Test func aCallFromTheAppProvesItIsConnected() {
        let used = SetupFixture.buildConnection(
            signedInAt: SetupFixture.nowMs, lastUsedAt: SetupFixture.nowMs + 1, path: .receptorAddress
        )
        #expect(find(used) == .connected)
    }

    @Test func aServerThatNeverSaysAnAppIsReadyIsNotWaitedFor() {
        var ready = ReadyConnections()
        ready.markUnsupported()
        #expect(find(hosted, ready) == .connected)
    }

    @Test func aSignInWithoutReceptorsServersIsConnectedAtOnce() {
        #expect(find(SetupFixture.buildConnection(signedInAt: 1)) == .connected)
    }

    @Test func addingThisPhoneWaitsForNoAppToCollectAnything() {
        #expect(find(hosted, addsThisPhone: true) == .connected)
    }

    @Test func anotherSignInOrNoneIsOnlyApproved() {
        #expect(find(nil) == .approved)
        #expect(find(SetupFixture.buildConnection(signedInAt: nil, path: .receptorAddress)) == .approved)
        #expect(find(SetupFixture.buildConnection(grant: "earlier", signedInAt: 1, path: .receptorAddress)) == .approved)
    }
}
