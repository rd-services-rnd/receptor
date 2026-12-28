import Foundation

public enum FilesRevokeInput {
    public static let allWord = "all"
    public static let minIdLength = 6
    public static let shortIdMessage = "give at least \(minIdLength) characters of the id"

    public static func parse(_ call: IosCommandCall) throws -> FileLinkTarget {
        let id = try call.args.getPositional(at: 0, label: "<id>|all")
        if id == allWord {
            return .all
        }
        guard id.count >= minIdLength else {
            throw UsageError(shortIdMessage)
        }
        return .id(prefix: id)
    }

    public static func buildSummary(count: Int) -> String {
        "revoked \(count) link\(count == 1 ? "" : "s")"
    }
}
