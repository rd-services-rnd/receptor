import Foundation
import ReceptorProtocol

public enum RemoteNarrowing: Sendable, Equatable {
    case pause
    case pauseAgent(ConnectionRef)
    case revokeConnection(ConnectionRef)
    case signOut(ConnectionRef)
    case disconnectAll

    public static let noSuchConnectionOutcome = "no such connection"
    public static let pausePlace = "your dashboard"

    public var kind: NarrowingKind {
        switch self {
        case .pause:
            return .pause
        case .pauseAgent:
            return .pauseAgent
        case .revokeConnection:
            return .revoke
        case .signOut:
            return .signOut
        case .disconnectAll:
            return .disconnectAll
        }
    }

    public var auditAction: OwnerAuditAction {
        switch self {
        case .pause:
            return .remotePause
        case .pauseAgent:
            return .remotePauseAgent
        case .revokeConnection:
            return .remoteRevoke
        case .signOut:
            return .signInEnded
        case .disconnectAll:
            return .remoteDisconnectAll
        }
    }

    public func toRefText() -> String {
        switch self {
        case .pause, .disconnectAll:
            return ""
        case .pauseAgent(let ref), .revokeConnection(let ref), .signOut(let ref):
            return ref.value
        }
    }

    public static func parse(kind: String?, ref: String?) throws -> RemoteNarrowing {
        guard let kind, let parsedKind = NarrowingKind(rawValue: kind) else {
            throw RemoteValidationError.unknownNarrowingKind
        }
        switch parsedKind {
        case .pause:
            try requireNoRef(ref)
            return .pause
        case .pauseAgent:
            return .pauseAgent(try ConnectionRef.parse(ref))
        case .signOut:
            return .signOut(try ConnectionRef.parse(ref))
        case .revoke:
            return .revokeConnection(try ConnectionRef.parse(ref))
        case .disconnectAll:
            try requireNoRef(ref)
            return .disconnectAll
        }
    }

    private static func requireNoRef(_ ref: String?) throws {
        guard ref == nil || ref == "" else {
            throw RemoteValidationError.unexpectedRef
        }
    }
}
