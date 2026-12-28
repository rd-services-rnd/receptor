import Foundation
import ReceptorProtocol

public enum IosCommandUsageError: Error, Sendable, Equatable {
    case noCommand
    case unknownCommand(String)
    case unknownSubcommand(group: String, word: String?)
    case invalidArguments(command: IosCommand, message: String)

    public var exitCode: ExitCode {
        .usage
    }

    public var message: String {
        switch self {
        case .noCommand:
            "receptor: name a command. Run 'receptor help'.\n"
        case .unknownCommand(let name):
            "receptor: unknown command '\(name)'. Run 'receptor help'.\n"
        case .unknownSubcommand(let group, let word):
            if let word {
                "receptor: unknown command '\(group) \(word)'\n\n" + IosCommandHelp.buildGroupHelp(group)
            } else {
                IosCommandHelp.buildGroupHelp(group)
            }
        case .invalidArguments(let command, let message):
            "receptor \(command.name): \(message)\nRun 'receptor \(command.name) --help'.\n"
        }
    }
}
