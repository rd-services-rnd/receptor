import Foundation
import ReceptorCore

enum CloudFiles {
    static func exists(_ url: URL) -> Bool {
        FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) || findPlaceholder(url) != nil
    }

    static func requireDownloaded(_ location: AppFileLocation) throws {
        guard !isDownloaded(location.url) else {
            return
        }
        do {
            try FileManager.default.startDownloadingUbiquitousItem(at: location.url)
        } catch {
            AppLog.record(.cloudDownloadNotStarted)
            throw FileReachText.buildSlow(location.agentPath)
        }
        throw FileReachText.buildDownloading(location.agentPath)
    }

    static func listNames(in folder: URL) throws -> [String] {
        let names = try FileManager.default.contentsOfDirectory(atPath: folder.path(percentEncoded: false))
        return Set(names.map { CloudPlaceholder.findRealName($0) ?? $0 }).sorted()
    }

    private static func isDownloaded(_ url: URL) -> Bool {
        guard findPlaceholder(url) == nil else {
            return false
        }
        do {
            let values = try url.resourceValues(forKeys: [.isUbiquitousItemKey, .ubiquitousItemDownloadingStatusKey, .isDirectoryKey])
            guard values.isUbiquitousItem == true, values.isDirectory != true else {
                return true
            }
            return values.ubiquitousItemDownloadingStatus != .notDownloaded
        } catch {
            AppLog.record(.cloudStatusUnreadable)
            return true
        }
    }

    private static func findPlaceholder(_ url: URL) -> URL? {
        let placeholder = url.deletingLastPathComponent().appending(path: CloudPlaceholder.buildName(url.lastPathComponent))
        return FileManager.default.fileExists(atPath: placeholder.path(percentEncoded: false)) ? placeholder : nil
    }
}
