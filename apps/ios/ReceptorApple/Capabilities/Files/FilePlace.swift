import Foundation
import ReceptorCore

struct FilePlace: Sendable, Equatable {
    let name: String
    let folder: String

    static func find(_ url: URL, in root: URL, rootPath: String) throws -> FilePlace? {
        let fileParts = try resolve(url)
        let rootParts = try resolve(root)
        guard let name = fileParts.last, fileParts.starts(with: rootParts) else {
            return nil
        }
        let inside = fileParts.dropFirst(rootParts.count)
        guard !inside.isEmpty else {
            return FilePlace(name: name, folder: (rootPath as NSString).deletingLastPathComponent)
        }
        return FilePlace(name: name, folder: ([rootPath] + inside.dropLast()).joined(separator: "/"))
    }

    func toVisible() -> FilePlace {
        FilePlace(name: RequestText.toVisibleLine(name), folder: RequestText.toVisibleLine(folder))
    }

    private static func resolve(_ url: URL) throws -> [String] {
        let target = url.resolvingSymlinksInPath()
        let canonical = try target.resourceValues(forKeys: [.canonicalPathKey]).canonicalPath
        return canonical.map { URL(filePath: $0).pathComponents } ?? target.pathComponents
    }
}
