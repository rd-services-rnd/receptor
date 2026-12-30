import Testing
@testable import ReceptorCore

@Suite struct JustSignedInTests {
    private static let signedInAtMs: Int64 = 1_000_000

    private func build(signedInAt: Int64?) -> Connection {
        Connection(
            id: "c1", clientId: "client", clientName: "Claude", redirectUri: "http://localhost/cb", grant: "g",
            createdAt: Self.signedInAtMs, lastUsedAt: Self.signedInAtMs, signedInAt: signedInAt
        )
    }

    @Test func aSignInIsNewsForTenMinutes() {
        let connection = build(signedInAt: Self.signedInAtMs)

        #expect(connection.hasJustSignedIn(nowMs: Self.signedInAtMs))
        #expect(connection.hasJustSignedIn(nowMs: Self.signedInAtMs + 599_999))
        #expect(!connection.hasJustSignedIn(nowMs: Self.signedInAtMs + 600_000))
    }

    @Test func aConnectionThatNeverFinishedSigningInIsNoNews() {
        #expect(!build(signedInAt: nil).hasJustSignedIn(nowMs: Self.signedInAtMs))
    }
}
