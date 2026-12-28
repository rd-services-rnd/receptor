import ReceptorProtocol

public struct CommandOutcome: Sendable, Equatable {
    public enum Problem: Sendable, Equatable {
        case refused(CommandFailure)
        case usage(String)
    }

    public let output: String
    public let exitCode: ExitCode
    public let problem: Problem?
    public let subject: ActivitySubject?

    public init(output: String, exitCode: ExitCode, problem: Problem? = nil, subject: ActivitySubject? = nil) {
        self.output = output
        self.exitCode = exitCode
        self.problem = problem
        self.subject = subject
    }

    public func about(_ subject: ActivitySubject?) -> CommandOutcome {
        CommandOutcome(output: output, exitCode: exitCode, problem: problem, subject: subject)
    }

    public func about(_ item: ActivityItem) -> CommandOutcome {
        about(ActivitySubject(item: item))
    }

    public static func ok(_ output: String) -> CommandOutcome {
        CommandOutcome(output: output, exitCode: .ok)
    }

    public static func refused(_ failure: CommandFailure) -> CommandOutcome {
        CommandOutcome(output: ToolRefusalText.build(failure), exitCode: failure.exitCode, problem: .refused(failure))
    }

    public static func usage(_ command: IosCommand, message: String) -> CommandOutcome {
        let error = IosCommandUsageError.invalidArguments(command: command, message: message)
        return CommandOutcome(output: error.message, exitCode: error.exitCode, problem: .usage(message))
    }
}

public struct CommandResult: Sendable, Equatable {
    public let outcome: CommandOutcome
    public let item: String?

    public init(_ outcome: CommandOutcome, item: String? = nil) {
        self.outcome = outcome
        self.item = item
    }
}
