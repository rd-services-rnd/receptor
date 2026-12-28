import Foundation

public enum RefusalReason: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case declined = "declined"
    case noAnswer = "no-answer"
    case askingPaused = "asking-paused"
    case busy = "busy"
    case readOnly = "read-only"
    case appNotAllowed = "app-not-allowed"
    case abilityOff = "ability-off"
    case notInPeople = "not-in-people"
    case hidden = "hidden"
    case never = "never"
    case notFound = "not-found"
    case ambiguous = "ambiguous"
    case paused = "paused"
    case unavailable = "unavailable"
    case failed = "failed"
    case locked = "locked"
    case noPin = "no-pin"
    case notPasswordField = "not-password-field"
    case noShell = "no-shell"
    case noSandbox = "no-sandbox"
    case sandboxFull = "sandbox-full"

    public var key: String {
        rawValue
    }

    public var exitCode: ExitCode {
        switch self {
        case .declined, .readOnly, .appNotAllowed, .abilityOff, .notInPeople,
                .hidden, .never, .locked, .noPin, .notPasswordField, .noShell:
            .denied
        case .noAnswer, .askingPaused, .busy:
            .retryLater
        case .notFound, .ambiguous, .failed:
            .failed
        case .paused, .unavailable, .noSandbox, .sandboxFull:
            .unavailable
        }
    }

    public static func find(_ key: String) -> RefusalReason? {
        RefusalReason(rawValue: key)
    }
}
