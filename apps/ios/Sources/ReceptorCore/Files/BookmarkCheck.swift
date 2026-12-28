import Foundation

public struct BookmarkFacts: Sendable, Equatable {
    public let isStale: Bool
    public let hasAccess: Bool
    public let exists: Bool
    public let pathComponents: [String]

    public init(isStale: Bool, hasAccess: Bool, exists: Bool, pathComponents: [String]) {
        self.isStale = isStale
        self.hasAccess = hasAccess
        self.exists = exists
        self.pathComponents = pathComponents
    }
}

public enum BookmarkDecision: Sendable, Equatable {
    case use
    case renew
    case missing

    static let trashFolders: Set<String> = [".Trash", ".Trashes"]

    public static func decide(_ facts: BookmarkFacts?) -> BookmarkDecision {
        guard let facts, facts.hasAccess, facts.exists, trashFolders.isDisjoint(with: facts.pathComponents) else {
            return .missing
        }
        return facts.isStale ? .renew : .use
    }
}

public enum CloudPlaceholder {
    private static let prefix = "."
    private static let suffix = ".icloud"

    public static func findRealName(_ name: String) -> String? {
        guard name.hasPrefix(prefix), name.hasSuffix(suffix), name.count > prefix.count + suffix.count else {
            return nil
        }
        return String(name.dropFirst(prefix.count).dropLast(suffix.count))
    }

    public static func buildName(_ realName: String) -> String {
        prefix + realName + suffix
    }
}
