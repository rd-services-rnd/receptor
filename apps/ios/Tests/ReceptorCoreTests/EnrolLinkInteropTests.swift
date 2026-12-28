import Foundation
import Testing
@testable import ReceptorCore

@Suite struct EnrolLinkInteropTests {
    @Test("a link the relay signed over the shared vector is accepted for the sign-in that made its challenge")
    func relaySignedLinkIsAccepted() throws {
        let vector = try RelayEnrolTestVector.load()
        let started = try GatewaySignIn.start(verifier: vector.verifier, nowMs: 1_000)
        let link = try #require(GatewaySignIn.parseAppAddress(vector.address))
        let key = RelayNarrowKey.parse(try RelayEnrolTestVector.loadRelayPublicKey())
        let verdict = EnrolLinkCheck.check(signIn: .started(started), link: link, nowMs: 1_000, key: key)
        guard case .confirm(let confirming) = verdict else {
            Issue.record("Expected a confirmation, got \(verdict)")
            return
        }
        #expect(confirming.account.value == "owner@example.com")
        #expect(confirming.grant.value == vector.grant)
    }
}
