import Foundation
import ReceptorCore

struct UploadedFiles: Sendable {
    let roots: AppFileRoots

    func requireFolder(_ folder: String, connectionId: String) throws {
        let scoped = try roots.scopedRoots(to: connectionId)
        guard scoped.isOutFolder(folder), AppFileRoots.findAbility(folder) != .health,
              let location = scoped.findLocation(folder),
              LocalFile.isFolder(location.url) || !FileManager.default.fileExists(atPath: location.url.path(percentEncoded: false)) else {
            throw Reasons.fail(.failed, FilesFetchInput.foreignFolderMessage)
        }
    }

    func save(_ files: [ReceivedFile], link: UploadLink) throws -> [SavedUpload] {
        try requireFolder(link.folder, connectionId: link.connectionId)
        let scoped = try roots.scopedRoots(to: link.connectionId)
        var saved: [SavedUpload] = []
        do {
            for file in files {
                saved.append(try Self.saveNew(file, folder: link.folder, roots: scoped))
            }
        } catch {
            discard(saved, link: link)
            throw error
        }
        return saved
    }

    func findActivityItem(_ saved: SavedUpload, link: UploadLink) -> ActivityItem? {
        do {
            return try roots.scopedRoots(to: link.connectionId).findLocation(saved.path)?.buildActivityItem()
        } catch {
            AppLog.record(.uploadedFileUnreadable)
            return nil
        }
    }

    func discard(_ saved: [SavedUpload], link: UploadLink) {
        for upload in saved {
            do {
                guard let location = try roots.scopedRoots(to: link.connectionId).findLocation(upload.path) else {
                    continue
                }
                try FileManager.default.removeItem(at: location.url)
            } catch {
                AppLog.record(.uploadNotRemoved)
            }
        }
    }

    private static func saveNew(_ file: ReceivedFile, folder: String, roots: AppFileRoots) throws -> SavedUpload {
        let staged = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { removeStaged(staged) }
        try file.bytes.write(to: staged)
        var attempt = 0
        while true {
            let name = file.name.buildCandidate(attempt: attempt)
            if let path = try moveIfFree(staged, to: "\(folder)/\(name)", roots: roots) {
                return SavedUpload(name: name, path: path)
            }
            attempt += 1
        }
    }

    private static func moveIfFree(_ staged: URL, to path: String, roots: AppFileRoots) throws -> String? {
        guard AppFileRoots.findAbility(path) != .health else {
            return nil
        }
        do {
            return try roots.moveNew(staged, to: path)
        } catch CocoaError.fileWriteFileExists {
            return nil
        }
    }

    private static func removeStaged(_ staged: URL) {
        guard FileManager.default.fileExists(atPath: staged.path(percentEncoded: false)) else {
            return
        }
        do {
            try FileManager.default.removeItem(at: staged)
        } catch {
            AppLog.record(.uploadNotRemoved)
        }
    }
}
