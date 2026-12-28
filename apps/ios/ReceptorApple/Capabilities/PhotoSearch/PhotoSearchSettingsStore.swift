import Foundation
import ReceptorCore

protocol PhotoSearchSettingsStoring: Sendable {
    func readFile() -> PhotoSearchSettingsFile
    func saveFile(_ file: PhotoSearchSettingsFile) -> Bool
    func save(_ settings: PhotoSearchSettings) -> Bool
}

extension PhotoSearchSettingsStoring {
    func read() -> PhotoSearchSettings { readFile().settings }

    func save(_ settings: PhotoSearchSettings) -> Bool {
        saveFile(PhotoSearchSettingsFile(settings: settings, pendingDeletion: readFile().pendingDeletion))
    }
}

final class FilePhotoSearchSettingsStore: PhotoSearchSettingsStoring, @unchecked Sendable {
    private let lock = NSLock()
    private let url: URL
    private let aside: URL

    init(folder: StorageFolder) {
        url = folder.fileUrl(.photoSearchSettings)
        aside = folder.fileUrl(.photoSearchSettingsUnreadable)
    }

    func readFile() -> PhotoSearchSettingsFile {
        lock.withLock { findFile() ?? .empty }
    }

    func save(_ settings: PhotoSearchSettings) -> Bool {
        lock.withLock {
            guard let file = findFile() else { return false }
            return write(PhotoSearchSettingsFile(settings: settings, pendingDeletion: file.pendingDeletion))
        }
    }

    func saveFile(_ file: PhotoSearchSettingsFile) -> Bool {
        lock.withLock {
            guard findFile() != nil else { return false }
            return write(file)
        }
    }

    private func write(_ file: PhotoSearchSettingsFile) -> Bool {
        do {
            let data = try VersionedFile.build(file)
            try data.write(to: url, options: [.atomic, StorageNames.dataWriteProtection])
            return true
        } catch {
            PhotoSearchLog.record(.settingsSaveFailed)
            return false
        }
    }

    private func findFile() -> PhotoSearchSettingsFile? {
        let data: Data
        do {
            data = try Data(contentsOf: url)
        } catch CocoaError.fileReadNoSuchFile {
            return .empty
        } catch {
            PhotoSearchLog.record(.settingsReadFailed)
            return nil
        }
        do {
            return try VersionedFile.parse(data, as: PhotoSearchSettingsFile.self)
        } catch VersionedFileError.newerVersion {
            PhotoSearchLog.record(.settingsNewer)
            return nil
        } catch {
            PhotoSearchLog.record(.settingsInvalid)
            do {
                if FileManager.default.fileExists(atPath: aside.path(percentEncoded: false)) {
                    try FileManager.default.removeItem(at: aside)
                }
                try FileManager.default.moveItem(at: url, to: aside)
                let recovered = PhotoSearchSettingsFile(
                    settings: PhotoSearchSettings(), pendingDeletion: PhotoPendingDeletion.none.addingClearAll()
                )
                _ = write(recovered)
                return recovered
            } catch {
                PhotoSearchLog.record(.settingsMoveFailed)
                return nil
            }
        }
    }
}
