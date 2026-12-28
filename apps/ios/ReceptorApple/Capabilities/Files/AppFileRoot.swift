import Foundation
import ReceptorCore

enum AppFileRoot: String, CaseIterable, Sendable, Equatable {
    case files = "files"
    case shared = "shared"
    case out = "out"

    var name: String {
        rawValue
    }

    static let outFolderName = "receptor-out"

    static func buildOutUrl() -> URL {
        URL.cachesDirectory.resolvingSymlinksInPath().appending(path: outFolderName, directoryHint: .isDirectory)
    }

    func findDefaultUrl() -> URL? {
        switch self {
        case .files:
            URL.documentsDirectory
        case .shared:
            nil
        case .out:
            Self.buildOutUrl()
        }
    }
}

struct AppFileLocation: Sendable {
    let root: AppFileRoot
    let url: URL
    let agentPath: String
    var access: ScopedAccess?

    var isHealth: Bool {
        AppFileRoots.findAbility(agentPath) == .health
    }

    var isRoot: Bool {
        agentPath == root.name
    }

    var isFolder: Bool {
        isRoot || LocalFile.isFolder(url)
    }

    func buildActivityItem(readingFrom readUrl: URL? = nil) -> ActivityItem? {
        guard !isHealth, !isFolder else {
            return nil
        }
        return .file(path: agentPath, version: LocalFile.findVersion(readUrl ?? url))
    }

    func endAccess() {
        access?.end()
    }

    func read<Answer>(_ body: (URL) throws -> Answer) throws -> Answer {
        guard root == .shared else {
            return try body(url)
        }
        try CloudFiles.requireDownloaded(self)
        return try CoordinatedRead.run(self, body: body)
    }
}
