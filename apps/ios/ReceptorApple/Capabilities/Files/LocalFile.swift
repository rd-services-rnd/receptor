import Foundation
import ReceptorCore

enum LocalFile {
    static func isFolder(_ url: URL) -> Bool {
        var isDirectory: ObjCBool = false
        return FileManager.default.fileExists(atPath: url.path(percentEncoded: false), isDirectory: &isDirectory)
            && isDirectory.boolValue
    }

    static func isFile(_ url: URL) -> Bool {
        FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) && !isFolder(url)
    }

    static func findVersion(_ url: URL) -> FileVersion? {
        do {
            return try readVersion(url)
        } catch {
            AppLog.record(.activityFileUnreadable)
            return nil
        }
    }

    static func readVersion(_ url: URL) throws -> FileVersion {
        var fresh = url
        fresh.removeAllCachedResourceValues()
        let values = try fresh.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey])
        return FileVersion(
            sizeBytes: Int64(values.fileSize ?? 0),
            modifiedMs: values.contentModificationDate.map(CommandTime.toMs)
        )
    }
}
