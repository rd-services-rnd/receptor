import Foundation

public enum StoredRemoteSeq: Sendable, Equatable {
    case noneApplied
    case applied(Int64)
    case unreadable

    public static func parse(
        _ stored: String?,
        recordInputFailure: (String) -> Void
    ) -> StoredRemoteSeq {
        guard let stored else {
            return .noneApplied
        }
        guard let seq = SignedNarrowing.findSeq(stored) else {
            recordInputFailure("Invalid stored remote seq")
            return .unreadable
        }
        return .applied(seq)
    }

    public static func toStored(_ seq: Int64) -> String {
        String(seq)
    }
}
