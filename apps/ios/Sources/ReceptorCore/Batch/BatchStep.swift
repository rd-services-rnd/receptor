public struct BatchStep: Sendable, Equatable {
    private static let wordsShownForAnUnknownCommand = 2

    public let number: Int
    public let call: IosCommandCall

    public static func parseAll(_ stdin: String?) throws -> [BatchStep] {
        let parsed = try BatchInput.parse(stdin).steps
        let steps = try parsed.enumerated().map { index, words in
            let number = index + 1
            do {
                return BatchStep(number: number, call: try parseCall(try words.get()))
            } catch let error as UsageError {
                throw UsageError("step \(number): \(error.message)")
            }
        }
        if let early = steps.dropLast().first(where: { $0.call.command == .shortcutsRun && !$0.call.isHelpWanted }) {
            throw UsageError("step \(early.number): shortcuts run can only be the last step, because it leaves Receptor")
        }
        return steps
    }

    public var line: String {
        call.line
    }

    public var receptorLine: String {
        "\(IosCommand.linePrefix) \(line)"
    }

    func buildFailure(_ failure: CommandFailure) -> CommandFailure {
        CommandFailure(
            exitCode: failure.exitCode,
            message: buildMessage(failure.message),
            refusal: failure.refusal,
            hint: failure.hint
        )
    }

    func buildOutcome(_ outcome: CommandOutcome) -> CommandOutcome {
        switch outcome.problem {
        case .refused(let failure): .refused(buildFailure(failure))
        case .usage(let message): .usage(.batch, message: buildMessage(message))
        case nil: outcome
        }
    }

    private func buildMessage(_ message: String) -> String {
        "step \(number) (\(call.command.name)): \(message)"
    }

    private static func parseCall(_ words: [String]) throws -> IosCommandCall {
        do {
            return try IosCommandCall.parse(argv: words)
        } catch let error as IosCommandUsageError {
            switch error {
            case .noCommand, .unknownCommand, .unknownSubcommand:
                throw UsageError("unknown command '\(words.prefix(wordsShownForAnUnknownCommand).joined(separator: " "))'")
            case .invalidArguments(_, let message):
                throw UsageError(message)
            }
        }
    }
}

extension IosCommandCall {
    private static let optionsLeftOut: Set<String> = [IosCommand.reasonOption]

    var line: String {
        ([command.name] + args.listWords(without: Self.optionsLeftOut).map(BatchWords.quote)).joined(separator: " ")
    }
}
