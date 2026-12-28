import Foundation

public enum IosCommandHelp {
    private static let optionColumn = 22
    private static let commandColumn = 28
    private static let optionWords: Set<String> = ["--help", "-h"]
    private static let overviewWords = optionWords.union(["help"])
    private static let asksNote = " (asks)"

    public static func findOverview(argv: [String], deviceNoun: String) -> String? {
        guard let first = argv.first, overviewWords.contains(first) else {
            return findGroupHelp(argv: argv)
        }
        if let group = argv.dropFirst().first, IosCommand.groups.contains(group) {
            return buildGroupHelp(group)
        }
        return buildOverview(deviceNoun: deviceNoun)
    }

    private static func findGroupHelp(argv: [String]) -> String? {
        guard let group = argv.first, IosCommand.groups.contains(group), IosCommand.find(argv: argv) == nil else {
            return nil
        }
        if let word = argv.dropFirst().first, !optionWords.contains(word) {
            return nil
        }
        return buildGroupHelp(group)
    }

    public static func buildOverview(deviceNoun: String) -> String {
        var text = "receptor: what this \(deviceNoun) can do\n\n"
        for command in IosCommand.allCases.sorted(by: { $0.name < $1.name }) {
            text += "  " + pad(command.name, column: commandColumn) + command.summary + buildAsksNote(command) + "\n"
        }
        return text + "\nAdd --help to any command for its options. Run 'receptor skill' for a short guide.\n"
    }

    public static func build(_ command: IosCommand) -> String {
        var text = "receptor \(command.name)"
        if !command.usage.isEmpty {
            text += " \(command.usage)"
        }
        text += " [options]\n\n\(command.summary)\(buildAsksNote(command))\n"
        if !command.details.isEmpty {
            text += "\n\(command.details)\n"
        }
        text += "\nOptions:\n"
        for option in command.allOptions {
            let left = "--\(option.name)" + (option.value.map { " \($0)" } ?? "")
            text += "  " + pad(left, column: optionColumn) + option.help + "\n"
        }
        return text
    }

    public static func buildGroupHelp(_ group: String) -> String {
        var text = "receptor \(group)\n\n"
        for command in IosCommand.listInGroup(group).sorted(by: { $0.name < $1.name }) {
            let left = command.name + (command.usage.isEmpty ? "" : " \(command.usage)")
            text += "  " + pad(left, column: commandColumn) + command.summary + buildAsksNote(command) + "\n"
        }
        return text + "\nAdd --help to any command for its options.\n"
    }

    private static func buildAsksNote(_ command: IosCommand) -> String {
        command.asks ? asksNote : ""
    }

    private static func pad(_ left: String, column: Int) -> String {
        if left.count < column {
            return left + String(repeating: " ", count: column - left.count)
        }
        return left + "\n" + String(repeating: " ", count: column + 2)
    }
}
