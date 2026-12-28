public struct ActivityFilePlace: Sendable, Equatable {
    public static let ownFolder = "Receptor’s folder"

    public let name: String
    public let folder: String?

    public init(name: String, folder: String?) {
        self.name = name
        self.folder = folder
    }

    public static func build(path: String, agentName: String) -> ActivityFilePlace {
        let parts = path.split(separator: "/").map(String.init)
        return ActivityFilePlace(
            name: RequestText.toVisibleLine(parts.last ?? path),
            folder: findFolder(parts, agentName: agentName).map(RequestText.toVisibleLine)
        )
    }

    private static func findFolder(_ parts: [String], agentName: String) -> String? {
        switch parts.first {
        case "out": "\(agentName)’s folder"
        case "files": ownFolder
        case "shared": parts.count > 2 ? parts[1] : nil
        default: nil
        }
    }
}
