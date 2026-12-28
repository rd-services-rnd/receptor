import Foundation
import ReceptorCore

final class FileHealthOwnerStore: HealthOwnerStoring, @unchecked Sendable {
    private let fileUrl: URL
    private let lock = NSLock()

    init(folder: StorageFolder) {
        fileUrl = folder.fileUrl(.healthOwners)
    }

    func find() throws -> HealthOwners {
        try lock.withLock { try read() }
    }

    func update(_ change: (HealthOwners) throws -> HealthOwners) throws {
        try lock.withLock {
            let next = try change(try read())
            do {
                try JSONEncoder().encode(next).write(to: fileUrl, options: [.atomic, StorageNames.dataWriteProtection])
            } catch {
                AppLog.record(.healthOwnersWriteFailed)
                throw Self.buildFailure()
            }
        }
    }

    func removeConnection(_ id: String) {
        do {
            try update { $0.removing(connectionIds: [id]) }
        } catch {
            AppLog.record(.healthOwnersNotRemoved)
        }
    }

    private func read() throws -> HealthOwners {
        guard FileManager.default.fileExists(atPath: fileUrl.path(percentEncoded: false)) else {
            return .none
        }
        do {
            return try JSONDecoder().decode(HealthOwners.self, from: Data(contentsOf: fileUrl))
        } catch {
            AppLog.record(.healthOwnersUnreadable)
            throw Self.buildFailure()
        }
    }

    private static func buildFailure() -> CommandFailure {
        Reasons.fail(.failed, "Receptor couldn't check which agent added that entry. Nothing was done.")
    }
}
