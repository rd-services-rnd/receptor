import Foundation
import ReceptorCore

final class FileOwnerStore: @unchecked Sendable {
    private enum StoredFile {
        case absent
        case read(OwnerState, isOlderVersion: Bool)
        case otherVersion
        case undecodable
        case unreadable
    }

    let canSave: Bool
    private let fileUrl: URL
    private let lock = NSLock()
    private var state: OwnerState = .initial

    init(folder: StorageFolder) {
        fileUrl = folder.fileUrl(.owner)
        switch Self.findStoredFile(at: fileUrl) {
        case .absent:
            canSave = true
        case .read(let stored, let isOlderVersion):
            canSave = true
            state = stored
            if isOlderVersion {
                saveUpgraded(stored)
            }
        case .otherVersion:
            canSave = false
        case .undecodable:
            canSave = Self.moveAside(fileUrl, to: folder.fileUrl(.ownerUnreadable))
        case .unreadable:
            canSave = false
        }
    }

    func find() -> OwnerState {
        lock.withLock { state }
    }

    func save(_ next: OwnerState) -> Bool {
        lock.withLock {
            guard canSave else {
                AppLog.record(.ownerWriteRefusedUnreadFile)
                return false
            }
            guard write(next) else {
                return false
            }
            state = next
            return true
        }
    }

    private func saveUpgraded(_ stored: OwnerState) {
        if write(stored) {
            AppLog.record(.ownerFileUpgraded)
        }
    }

    private func write(_ next: OwnerState) -> Bool {
        do {
            let data = try OwnerFile.build(next)
            try data.write(to: fileUrl, options: [.atomic, StorageNames.dataWriteProtection])
            return true
        } catch {
            AppLog.record(.ownerWriteFailed)
            return false
        }
    }

    private static func moveAside(_ fileUrl: URL, to asideUrl: URL) -> Bool {
        let fileManager = FileManager.default
        guard !fileManager.fileExists(atPath: asideUrl.path(percentEncoded: false)) else {
            AppLog.record(.ownerMoveAsideFailed)
            return false
        }
        do {
            try fileManager.moveItem(at: fileUrl, to: asideUrl)
            AppLog.record(.ownerUnreadableMovedAside)
            return true
        } catch {
            AppLog.record(.ownerMoveAsideFailed)
            return false
        }
    }

    private static func findStoredFile(at fileUrl: URL) -> StoredFile {
        guard FileManager.default.fileExists(atPath: fileUrl.path(percentEncoded: false)) else {
            return .absent
        }
        let data: Data
        do {
            data = try Data(contentsOf: fileUrl)
        } catch {
            AppLog.record(.ownerReadFailed)
            return .unreadable
        }
        do {
            let stored = try OwnerFile.parse(data)
            return .read(stored, isOlderVersion: try OwnerFile.findVersion(data) != OwnerFile.currentVersion)
        } catch OwnerFileError.otherVersion {
            AppLog.record(.ownerFileOtherVersion)
            return .otherVersion
        } catch {
            AppLog.record(.ownerUndecodable)
            return .undecodable
        }
    }
}
