import Foundation
import ReceptorCore

struct FileRemoteSeqStore: RemoteSeqStore {
    private let fileUrl: URL

    init(folder: StorageFolder) {
        fileUrl = folder.fileUrl(.remoteSeq)
    }

    func findStoredSeq() -> String? {
        guard FileManager.default.fileExists(atPath: fileUrl.path(percentEncoded: false)) else {
            return nil
        }
        do {
            return try String(contentsOf: fileUrl, encoding: .utf8)
        } catch {
            AppLog.record(.remoteSeqReadFailed)
            return nil
        }
    }

    func saveStoredSeq(_ stored: String) throws {
        try Data(stored.utf8).write(to: fileUrl, options: [.atomic, StorageNames.dataWriteProtection])
    }
}
