import Foundation

public struct PickedItem: Sendable, Equatable {
    public let name: String
    public let isFolder: Bool
    public let bookmark: Data
    public let knownItemId: String?

    public init(name: String, isFolder: Bool, bookmark: Data, knownItemId: String?) {
        self.name = name
        self.isFolder = isFolder
        self.bookmark = bookmark
        self.knownItemId = knownItemId
    }
}

public struct SharedItem: Codable, Sendable, Equatable, Identifiable {
    public static let rootName = "shared"
    private static let auditSeparator = ": "
    static let fallbackName = "Shared"

    public let id: String
    public let name: String
    public let isFolder: Bool
    public let bookmark: Data
    public let connectionIds: [String]

    public init(id: String, name: String, isFolder: Bool, bookmark: Data, connectionIds: [String]) {
        self.id = id
        self.name = name
        self.isFolder = isFolder
        self.bookmark = bookmark
        self.connectionIds = Set(connectionIds).sorted()
    }

    public var agentPath: String {
        Self.rootName + "/" + name
    }

    public func isShared(with connectionId: String) -> Bool {
        connectionIds.contains(connectionId)
    }

    public func buildAuditDetail(scope: String) -> String {
        scope + Self.auditSeparator + name.replacingOccurrences(of: Self.auditSeparator, with: " ")
    }

    func with(bookmark: Data? = nil, connectionIds: [String]? = nil) -> SharedItem {
        SharedItem(
            id: id,
            name: name,
            isFolder: isFolder,
            bookmark: bookmark ?? self.bookmark,
            connectionIds: connectionIds ?? self.connectionIds
        )
    }

    static func buildName(_ picked: String, taken: [String]) -> String {
        let shown = ShownText.clean(picked.replacingOccurrences(of: "/", with: " "))
        let isUsable = !shown.isEmpty && shown != "." && shown != ".."
        let base = isUsable ? shown : fallbackName
        let used = Set(taken.map { $0.lowercased() })
        guard used.contains(base.lowercased()) else {
            return base
        }
        let split = splitExtension(base)
        var number = 2
        while used.contains("\(split.stem) \(number)\(split.suffix)".lowercased()) {
            number += 1
        }
        return "\(split.stem) \(number)\(split.suffix)"
    }

    private static func splitExtension(_ name: String) -> (stem: String, suffix: String) {
        guard let dot = name.lastIndex(of: "."), dot != name.startIndex else {
            return (name, "")
        }
        return (String(name[..<dot]), String(name[dot...]))
    }
}
