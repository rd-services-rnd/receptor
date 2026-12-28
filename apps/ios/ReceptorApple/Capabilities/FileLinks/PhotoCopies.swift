import Foundation
import ReceptorCore

struct PhotoCopies: Sendable {
    static let folderName = "receptor-sends"
    static let partName = ".part"
    static let unlinkedKeepMs: Int64 = 3_600_000

    struct Target: Sendable {
        let folder: URL
        let url: URL
    }

    let folder: URL
    let clock: any Clock

    static func buildDefault() -> PhotoCopies {
        PhotoCopies(folder: URL.cachesDirectory.appending(path: folderName, directoryHint: .isDirectory), clock: SystemClock())
    }

    func buildTarget(id: String, editedMs: Int64, name: String) -> Target {
        let safeName = name.replacingOccurrences(of: "/", with: "_")
        let copyFolder = buildFolder(id: id).appending(path: String(editedMs), directoryHint: .isDirectory)
        return Target(folder: copyFolder, url: copyFolder.appending(path: safeName, directoryHint: .notDirectory))
    }

    func isFinished(_ target: Target) -> Bool {
        FileManager.default.fileExists(atPath: target.url.path(percentEncoded: false))
    }

    func createPart(_ target: Target) throws -> URL {
        try FileManager.default.createDirectory(
            at: target.folder,
            withIntermediateDirectories: true,
            attributes: [.protectionKey: StorageNames.fileProtection]
        )
        let part = target.folder.appending(path: UUID().uuidString + Self.partName, directoryHint: .notDirectory)
        return part
    }

    func finish(_ target: Target, part: URL) throws {
        try FileManager.default.setAttributes(
            [.protectionKey: StorageNames.fileProtection],
            ofItemAtPath: part.path(percentEncoded: false)
        )
        if isFinished(target) {
            try FileManager.default.removeItem(at: part)
        } else {
            try FileManager.default.moveItem(at: part, to: target.url)
        }
    }

    func find(id: String, version: FileVersion) -> URL? {
        listCopies(in: buildFolder(id: id)).first { readVersion($0) == version }
    }

    func removeUnused(keeping links: [FileLink]) {
        let kept = Set(links.compactMap { link -> URL? in
            guard case .photo(let id) = FilesShareSource.find(link.path) else {
                return nil
            }
            return find(id: id, version: link.version)?.standardizedFileURL
        })
        for photoFolder in listContents(of: folder) {
            for copyFolder in listContents(of: photoFolder) where isOld(copyFolder) {
                if !listContents(of: copyFolder).contains(where: { kept.contains($0.standardizedFileURL) }) {
                    remove(copyFolder)
                }
            }
        }
    }

    private func buildFolder(id: String) -> URL {
        let safeId = String(id.map { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-") ? $0 : "_" })
        return folder.appending(path: safeId, directoryHint: .isDirectory)
    }

    private func listCopies(in photoFolder: URL) -> [URL] {
        listContents(of: photoFolder).flatMap(listContents(of:)).filter { !$0.lastPathComponent.hasSuffix(Self.partName) }
    }

    private func listContents(of url: URL) -> [URL] {
        guard LocalFile.isFolder(url) else {
            return []
        }
        do {
            return try FileManager.default.contentsOfDirectory(at: url, includingPropertiesForKeys: nil)
        } catch {
            AppLog.record(.photoOriginalFailed)
            return []
        }
    }

    private func readVersion(_ url: URL) -> FileVersion? {
        do {
            return try LocalFile.readVersion(url)
        } catch {
            AppLog.record(.linkedFileUnreadable)
            return nil
        }
    }

    private func isOld(_ copyFolder: URL) -> Bool {
        guard let modifiedMs = readVersion(copyFolder)?.modifiedMs else {
            return false
        }
        return clock.nowMs() - modifiedMs > Self.unlinkedKeepMs
    }

    private func remove(_ copyFolder: URL) {
        do {
            try FileManager.default.removeItem(at: copyFolder)
        } catch {
            AppLog.record(.photoCopyNotRemoved)
        }
    }
}
