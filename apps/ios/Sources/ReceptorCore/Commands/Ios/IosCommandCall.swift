import Foundation

public struct IosCommandCall: Sendable, Equatable {
    public let command: IosCommand
    public let args: ParsedArgs
    public let stdin: String?

    private init(command: IosCommand, args: ParsedArgs, stdin: String?) {
        self.command = command
        self.args = args
        self.stdin = stdin
    }

    public var positionals: [String] {
        args.positionals
    }

    public var isHelpWanted: Bool {
        args.hasFlag("help")
    }

    public var isJson: Bool {
        args.hasFlag("json")
    }

    public static func parse(argv: [String], stdin: String? = nil) throws -> IosCommandCall {
        guard let first = argv.first else {
            throw IosCommandUsageError.noCommand
        }
        let command = try findCommand(argv: argv, first: first)
        let rest = Array(argv.dropFirst(command.words.count))
        let args: ParsedArgs
        do {
            args = try ParsedArgs.parse(argv: rest, options: command.allOptions)
        } catch let error as UsageError {
            throw IosCommandUsageError.invalidArguments(command: command, message: error.message)
        }
        if !args.hasFlag("help") {
            try requireArgumentCount(command: command, count: args.positionals.count)
        }
        return IosCommandCall(command: command, args: args, stdin: stdin)
    }

    private static func findCommand(argv: [String], first: String) throws -> IosCommand {
        let match = IosCommand.allCases
            .filter { argv.starts(with: $0.words) }
            .max { $0.words.count < $1.words.count }
        if let match {
            return match
        }
        guard IosCommand.groups.contains(first) else {
            throw IosCommandUsageError.unknownCommand(first)
        }
        let word = argv.dropFirst().first
        let isHelp = word == nil || word == "--help" || word == "-h"
        throw IosCommandUsageError.unknownSubcommand(group: first, word: isHelp ? nil : word)
    }

    private static func requireArgumentCount(command: IosCommand, count: Int) throws {
        let required = command.arguments.filter(\.isRequired)
        if count < required.count {
            throw IosCommandUsageError.invalidArguments(command: command, message: "missing \(required[count].label)")
        }
        if count > command.arguments.count, !command.arguments.contains(where: \.isRepeated) {
            let message = command.arguments.isEmpty
                ? "takes no arguments"
                : "takes at most \(command.arguments.count) argument\(command.arguments.count == 1 ? "" : "s")"
            throw IosCommandUsageError.invalidArguments(command: command, message: message)
        }
    }
}

extension IosCommandCall {
    public var reason: String? {
        args.findOpt(IosCommand.reasonOption)
    }
}
