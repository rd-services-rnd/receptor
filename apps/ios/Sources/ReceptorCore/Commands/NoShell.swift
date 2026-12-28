import Foundation
import ReceptorProtocol

public enum NoShell {
    public static let background = "`background`"
    public static let triggerRun = "`receptor trigger add --run`"
    public static let triggerSkipped = "its agent runs no code"
    private static let hint = "This phone has no shell. Each exec runs one receptor command, with plain or quoted words."

    public static func buildRefusal(_ what: String) -> CommandFailure {
        Reasons.fail(.noShell, "\(what) can't be used here.", hint: hint)
    }

    public static func buildRefusalText(_ what: String) -> String {
        ToolRefusalText.build(buildRefusal(what))
    }
}
