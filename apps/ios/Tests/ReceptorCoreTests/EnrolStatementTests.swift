import Foundation
import Testing
@testable import ReceptorCore

@Suite struct EnrolStatementTests {
    @Test("the relay's shared vector gives the five lines the relay signs")
    func sharedVectorGivesTheFiveLines() throws {
        let vector = try RelayEnrolTestVector.load()
        let grant = try #require(GatewayGrant.find(vector.grant))
        let account = try #require(GatewayAccount.find(vector.account))
        #expect(vector.grant == "user_owner1." + String(repeating: "c", count: 64))
        #expect(vector.statement == "receptor-relay-v1\nenrol\nE9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM\nuser_owner1.\(String(repeating: "c", count: 64))\nowner@example.com")
        #expect(EnrolStatement.build(challenge: vector.challenge, grant: grant, account: account) == Data(vector.statement.utf8))
    }

    @Test("the vector's challenge is the one the phone's own verifier gives")
    func vectorChallengeComesFromTheVerifier() throws {
        let vector = try RelayEnrolTestVector.load()
        #expect(GatewaySignIn.buildChallenge(verifier: vector.verifier) == vector.challenge)
    }

    @Test("an account is signed as written, with its punctuation")
    func accountIsSignedAsWritten() throws {
        let vector = try RelayEnrolTestVector.load()
        let grant = try #require(GatewayGrant.find(vector.grant))
        let account = try #require(GatewayAccount.find("o'brien+receptor@example.com"))
        let statement = EnrolStatement.build(challenge: vector.challenge, grant: grant, account: account)
        let lines = String(decoding: statement, as: UTF8.self).split(separator: "\n", omittingEmptySubsequences: false).map(String.init)
        #expect(lines == ["receptor-relay-v1", "enrol", vector.challenge, vector.grant, "o'brien+receptor@example.com"])
    }

    @Test("every relay statement starts with the same label and its purpose")
    func everyStatementStartsWithLabelAndPurpose() throws {
        #expect(RelayStatement.build(purpose: "thing", fields: ["a", "b"]) == Data("receptor-relay-v1\nthing\na\nb".utf8))
        let narrow = try RelayEnrolTestVector.loadRelayNarrowVector()
        let narrowing = try RemoteNarrowing.parse(kind: narrow.kind, ref: narrow.ref)
        let statement = NarrowStatement.build(phoneId: try RelayPhoneId.parse(narrow.phoneId), seq: narrow.seq, narrowing: narrowing)
        #expect(String(decoding: statement, as: UTF8.self) == narrow.statement)
    }
}
