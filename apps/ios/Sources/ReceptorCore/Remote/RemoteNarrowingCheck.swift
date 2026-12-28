import Foundation

public enum RemoteNarrowingCheck {
    public enum Verdict: Sendable, Equatable {
        case apply(seq: Int64, narrowing: RemoteNarrowing)
        case refuse(Refusal)
    }

    public enum Refusal: String, Sendable, Equatable {
        case noKeyBuiltIn = "Remote narrowing refused: no relay key built in"
        case keyUnreadable = "Remote narrowing refused: built-in relay key unreadable"
        case noVerifier = "Remote narrowing refused: no P-256 verifier on this phone"
        case badSignature = "Remote narrowing refused: signature does not verify"
        case notNewer = "Remote narrowing refused: sequence not above the last applied"
        case storedSeqUnreadable = "Remote narrowing refused: stored sequence unreadable"

        public var logEvent: String {
            rawValue
        }
    }

    public static func check(
        signed: SignedNarrowing,
        phoneId: RelayPhoneId,
        key: RelayNarrowKey,
        lastApplied: StoredRemoteSeq
    ) -> Verdict {
        switch key {
        case .notBuiltIn:
            return .refuse(.noKeyBuiltIn)
        case .unreadable:
            return .refuse(.keyUnreadable)
        case .noVerifier:
            return .refuse(.noVerifier)
        case .builtIn:
            break
        }
        let statement = NarrowStatement.build(
            phoneId: phoneId,
            seq: signed.seq,
            narrowing: signed.narrowing
        )
        guard key.isSignedBy(statement: statement, signature: signed.signature) else {
            return .refuse(.badSignature)
        }
        switch lastApplied {
        case .unreadable:
            return .refuse(.storedSeqUnreadable)
        case .applied(let lastSeq):
            if signed.seq <= lastSeq {
                return .refuse(.notNewer)
            }
        case .noneApplied:
            break
        }
        return .apply(seq: signed.seq, narrowing: signed.narrowing)
    }
}
