import Foundation
import ReceptorProtocol

public struct UsageError: Error, Sendable, Equatable {
    public let message: String

    public init(_ message: String) {
        self.message = message
    }
}

public struct CommandFailure: Error, Sendable, Equatable {
    public let exitCode: ExitCode
    public let message: String
    public let refusal: RefusalReason?
    public let hint: String?

    public init(
        exitCode: ExitCode,
        message: String,
        refusal: RefusalReason? = nil,
        hint: String? = nil
    ) {
        self.exitCode = exitCode
        self.message = message
        self.refusal = refusal
        self.hint = hint
    }

    public var reason: String? {
        refusal?.rawValue
    }
}

public enum Reasons {
    public static func fail(
        _ refusal: RefusalReason,
        _ message: String,
        hint: String? = nil
    ) -> CommandFailure {
        CommandFailure(
            exitCode: refusal.exitCode,
            message: message,
            refusal: refusal,
            hint: hint
        )
    }
}
