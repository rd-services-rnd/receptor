import Foundation
import ReceptorCore

struct HealthFiles: Sendable {
    static let folderName = "health"
    static let keepMs: Int64 = 86_400_000
    static let writingOptions: Data.WritingOptions = [.atomic, .completeFileProtection]

    let outUrl: URL

    static func buildDefault() -> HealthFiles {
        HealthFiles(outUrl: AppFileRoot.buildOutUrl())
    }

    static func write(_ data: Data, to url: URL) throws {
        let folder = url.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try excludeFromBackup(folder)
        try data.write(to: url, options: writingOptions)
        try excludeFromBackup(url)
    }

    func sweep(_ state: OwnerState, nowMs: Int64) {
        for agentUrl in listFolder(outUrl) {
            let folder = agentUrl.appending(path: Self.folderName, directoryHint: .isDirectory)
            guard state.canUseHealth(connectionId: agentUrl.lastPathComponent) else {
                delete(folder)
                continue
            }
            for file in listFolder(folder) where isOld(file, nowMs: nowMs) {
                delete(file)
            }
        }
    }

    private static func excludeFromBackup(_ url: URL) throws {
        var url = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try url.setResourceValues(values)
    }

    private func listFolder(_ url: URL) -> [URL] {
        guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else {
            return []
        }
        do {
            return try FileManager.default.contentsOfDirectory(at: url, includingPropertiesForKeys: [.contentModificationDateKey])
        } catch {
            AppLog.record(.healthFilesUnlisted)
            return []
        }
    }

    private func isOld(_ url: URL, nowMs: Int64) -> Bool {
        do {
            guard let modified = try url.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate else {
                return true
            }
            return nowMs - CommandTime.toMs(modified) >= Self.keepMs
        } catch {
            AppLog.record(.healthFilesUnlisted)
            return true
        }
    }

    private func delete(_ url: URL) {
        guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else {
            return
        }
        do {
            try FileManager.default.removeItem(at: url)
        } catch {
            AppLog.record(.healthFileNotDeleted)
        }
    }
}
