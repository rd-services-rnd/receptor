import Foundation
import ReceptorCore

final class VersionedFileStore<Content: VersionedFileContent>: @unchecked Sendable {
    private enum StoredFile {
        case absent
        case read(Content)
        case unusable(canReplace: Bool)
    }

    private let fileUrl: URL
    private let canSave: Bool
    private let lock = NSLock()
    private var content: Content

    init(folder: StorageFolder, name: StorageFileName, unreadableName: StorageFileName) {
        fileUrl = folder.fileUrl(name)
        switch Self.findStoredFile(at: fileUrl, asideUrl: folder.fileUrl(unreadableName)) {
        case .absent:
            canSave = true
            content = .empty
        case .read(let stored):
            canSave = true
            content = stored
        case .unusable(let canReplace):
            canSave = canReplace
            content = .empty
        }
    }

    func find() -> Content {
        lock.withLock { content }
    }

    func save(_ next: Content) -> Bool {
        lock.withLock { write(next) }
    }

    func change<Answer>(_ plan: (Content) -> (next: Content, answer: Answer)) -> Answer? {
        lock.withLock {
            let planned = plan(content)
            guard planned.next == content || write(planned.next) else {
                return nil
            }
            return planned.answer
        }
    }

    private func write(_ next: Content) -> Bool {
        guard canSave else {
            AppLog.record(.versionedFileWriteRefused)
            return false
        }
        do {
            try VersionedFile.build(next).write(to: fileUrl, options: [.atomic, StorageNames.dataWriteProtection])
            content = next
            return true
        } catch {
            AppLog.record(.versionedFileWriteFailed)
            return false
        }
    }

    private static func findStoredFile(at fileUrl: URL, asideUrl: URL) -> StoredFile {
        guard FileManager.default.fileExists(atPath: fileUrl.path(percentEncoded: false)) else {
            return .absent
        }
        let data: Data
        do {
            data = try Data(contentsOf: fileUrl)
        } catch {
            AppLog.record(.versionedFileReadFailed)
            return .unusable(canReplace: false)
        }
        do {
            return .read(try VersionedFile.parse(data, as: Content.self))
        } catch VersionedFileError.newerVersion {
            AppLog.record(.versionedFileNewer)
            return .unusable(canReplace: false)
        } catch {
            AppLog.record(.versionedFileUndecodable)
            return .unusable(canReplace: moveAside(fileUrl, to: asideUrl))
        }
    }

    private static func moveAside(_ fileUrl: URL, to asideUrl: URL) -> Bool {
        let fileManager = FileManager.default
        guard !fileManager.fileExists(atPath: asideUrl.path(percentEncoded: false)) else {
            AppLog.record(.versionedFileMoveAsideFailed)
            return false
        }
        do {
            try fileManager.moveItem(at: fileUrl, to: asideUrl)
            AppLog.record(.versionedFileMovedAside)
            return true
        } catch {
            AppLog.record(.versionedFileMoveAsideFailed)
            return false
        }
    }
}

struct FileActivityReferenceStore: ActivityReferenceStore {
    private let file: VersionedFileStore<ActivityReferencesFile>

    init(folder: StorageFolder) {
        file = VersionedFileStore(folder: folder, name: .activityReferences, unreadableName: .activityReferencesUnreadable)
    }

    func find() -> ActivityReferencesFile {
        file.find()
    }

    func update(_ change: (ActivityReferencesFile) -> ActivityReferencesFile) -> Bool {
        file.change { (change($0), true) } ?? false
    }
}

struct FileLinkFileStore: FileLinkStore {
    private let file: VersionedFileStore<FileLinksFile>

    init(folder: StorageFolder) {
        file = VersionedFileStore(folder: folder, name: .fileLinks, unreadableName: .fileLinksUnreadable)
    }

    func find() -> FileLinksFile {
        file.find()
    }

    func save(_ links: FileLinksFile) -> Bool {
        file.save(links)
    }
}
