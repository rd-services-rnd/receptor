import Foundation
import ReceptorCore

extension StorageFolder {
    static let namesReadAtStart: [StorageFileName] = [
        .owner, .oauth, .sharing, .sharedFiles, .fileLinks, .activityReferences, .shortcuts, .healthOwners, .problems,
        .accessAsks, .photoSearchSettings, .permissionRequests,
    ]

    func checkFilesReadAtStart() -> [StoredFileCheck] {
        Self.namesReadAtStart.map(checkFile)
    }

    private func checkFile(_ name: StorageFileName) -> StoredFileCheck {
        let url = fileUrl(name)
        guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else {
            return .absent
        }
        do {
            let handle = try FileHandle(forReadingFrom: url)
            _ = try handle.read(upToCount: 1)
            try handle.close()
            return .readable
        } catch {
            AppLog.record(.storedFileUnreadableAtStart)
            return .unreadable
        }
    }
}
