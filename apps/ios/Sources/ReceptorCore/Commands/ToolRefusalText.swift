import Foundation

public enum ToolRefusalText {
    public static func build(_ failure: CommandFailure) -> String {
        var result = "receptor: "
        if let reason = failure.reason {
            result += "\(reason): "
        }
        result += "\(failure.message)\n"
        if let hint = failure.hint {
            result += "hint: \(hint)\n"
        }
        return result
    }
}
