import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

@Suite struct SignedNarrowingTests {
    private let validSignature = String(repeating: "A", count: 85) + "Q"

    @Test func parsesFourFieldsAndRoundTripsWireFormat() throws {
        let json = """
        {"seq":1763337600123,"kind":"revoke","ref":"abcd2345","signature":"\(validSignature)"}
        """
        let parsed = try SignedNarrowing.parse(jsonData: Data(json.utf8))
        #expect(parsed.seq == 1763337600123)
        #expect(parsed.narrowing == .revokeConnection(try ConnectionRef.parse("abcd2345")))
        #expect(parsed.signature.count == 64)

        let wireData = try parsed.toWireData()
        let again = try SignedNarrowing.parse(jsonData: wireData)
        #expect(again == parsed)
    }

    @Test func rejectsBooleansFloatsStringsExtraKeysAndBadSignaturesForSeqAndFields() {
        let bodies = [
            """
            {"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":5,"kind":"pause","ref":"","signature":"\(validSignature)","resume":true}
            """,
            """
            {"seq":5,"seq":6,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":"5","kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":true,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":false,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":0,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":-5,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":5.5,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":5.0,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":1e2,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":9007199254740992,"kind":"pause","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":5,"kind":"resume","ref":"","signature":"\(validSignature)"}
            """,
            """
            {"seq":5,"kind":"pause","ref":"abcd2345","signature":"\(validSignature)"}
            """,
            """
            {"seq":5,"kind":"pause","ref":"","signature":"\(String(validSignature.dropLast()))"}
            """,
            """
            {"seq":5,"kind":"pause","ref":"","signature":"\(String(validSignature.dropLast()))="}
            """,
            """
            {"seq":5,"kind":"pause","ref":"","signature":"\(validSignature)\n"}
            """,
            """
            {"seq":5,"kind":"pause","ref":"","signature":5}
            """,
        ]
        for body in bodies {
            #expect(throws: (any Error).self, "Expected refusal for: \(body)") {
                try SignedNarrowing.parse(jsonData: Data(body.utf8))
            }
        }
    }

    @Test func rejectsNonZeroTrailingBitsInSignatureAndAcceptsMaxSeq() throws {
        for last in ["B", "R", "h", "x", "_"] {
            let bad = String(validSignature.dropLast()) + last
            let json = """
            {"seq":5,"kind":"pause","ref":"","signature":"\(bad)"}
            """
            #expect(throws: (any Error).self) {
                try SignedNarrowing.parse(jsonData: Data(json.utf8))
            }
        }

        let maxJson = """
        {"seq":9007199254740991,"kind":"pause","ref":"","signature":"\(validSignature)"}
        """
        let parsed = try SignedNarrowing.parse(jsonData: Data(maxJson.utf8))
        #expect(parsed.seq == SignedNarrowing.maxSeq)
    }

    @Test func validatesPhoneIdAndConnectionRefStrictly() throws {
        #expect(try RelayPhoneId.parse("0123456789ab").value == "0123456789ab")
        for bad in [nil, "", "0123456789AB", "0123456789a", "0123456789abc", "0123456789ag", "0123456789ab\n"] {
            #expect(throws: (any Error).self) {
                try RelayPhoneId.parse(bad)
            }
        }

        #expect(try ConnectionRef.parse("abcd2345").value == "abcd2345")
        for bad in [nil, "", "ABCD", "a b", "abc/def", String(repeating: "a", count: 33), "abcd\n"] {
            #expect(throws: (any Error).self) {
                try ConnectionRef.parse(bad)
            }
        }
    }

    @Test func storedRemoteSeqParsesValidAndLogsInvalid() {
        var failures: [String] = []
        #expect(StoredRemoteSeq.parse(nil, recordInputFailure: { failures.append($0) }) == .noneApplied)
        #expect(
            StoredRemoteSeq.parse(
                StoredRemoteSeq.toStored(1763337600123),
                recordInputFailure: { failures.append($0) }
            ) == .applied(1763337600123)
        )
        #expect(
            StoredRemoteSeq.parse(
                StoredRemoteSeq.toStored(SignedNarrowing.maxSeq),
                recordInputFailure: { failures.append($0) }
            ) == .applied(SignedNarrowing.maxSeq)
        )
        #expect(failures.isEmpty)

        let badRows = ["", " ", "0", "-1", "+1", "01", "x", "1.5", " 12", "12 ", "9007199254740992", "9223372036854775808"]
        for row in badRows {
            var logged: [String] = []
            #expect(StoredRemoteSeq.parse(row, recordInputFailure: { logged.append($0) }) == .unreadable)
            #expect(logged == ["Invalid stored remote seq"])
        }
    }
}
