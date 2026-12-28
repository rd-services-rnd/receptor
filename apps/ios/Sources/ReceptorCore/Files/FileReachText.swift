import Foundation

public enum FileReachText {
    public static let requestCommand = "receptor files request \"<what you need>\""
    public static let askHint = "To ask for a folder or file, run \(requestCommand)."
    public static let roots = "files/, shared/ and out/"

    public static func buildOutOfReach(_ path: String) -> CommandFailure {
        Reasons.fail(.notFound, "Receptor can't reach \(path).", hint: "It reaches files under \(roots). \(askHint)")
    }

    public static func buildFolder(_ path: String) -> CommandFailure {
        Reasons.fail(.failed, "Receptor can't open \(path), because it's a folder.", hint: "Use receptor files list \(path).")
    }

    public static func buildMissing(_ path: String) -> CommandFailure {
        Reasons.fail(.notFound, "Receptor can't find \(path) on the phone.", hint: askHint)
    }

    public static func buildDownloading(_ path: String, percent: Int? = nil) -> CommandFailure {
        let progress = percent.map { " (\($0)%)" } ?? ""
        return Reasons.fail(.unavailable, "Receptor is still downloading \(path) from iCloud\(progress).", hint: "Run it again in a minute.")
    }

    public static func buildSlow(_ path: String) -> CommandFailure {
        Reasons.fail(.unavailable, "Receptor couldn't open \(path) in time.", hint: "Run it again in a minute.")
    }

    public static func buildDeclined(ownerName: String) -> CommandFailure {
        Reasons.fail(.declined, "\(ownerName) didn't share anything.", hint: "Don't ask again for an hour.")
    }

    public static func buildBusy() -> CommandFailure {
        Reasons.fail(.busy, "Your last request is still waiting on the phone.", hint: "Wait for an answer to it first.")
    }
}
