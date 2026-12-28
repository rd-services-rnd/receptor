import Foundation

public enum RemoteValidationError: Error, Sendable, Equatable {
    case unreadablePhoneId
    case unreadableConnectionRef
    case unknownNarrowingKind
    case unexpectedRef
    case unreadableSignedNarrowing
    case unreadableSeq
    case unreadableSignature
}
