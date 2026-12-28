import Foundation

public enum HealthAuditLine {
    public static func build(_ call: IosCommandCall, line: String) -> String {
        guard call.command.ability == .health else {
            return line
        }
        let type = call.positionals.first.flatMap(HealthType.init(rawValue:))
        return ([IosCommand.linePrefix, call.command.name] + [type?.key].compactMap { $0 }).joined(separator: " ")
    }
}
