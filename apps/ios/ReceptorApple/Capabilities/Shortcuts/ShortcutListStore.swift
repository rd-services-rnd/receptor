import Foundation

protocol ShortcutList: Sendable {
    func list() -> [OwnerShortcut]
}

final class ShortcutListStore: ShortcutList, @unchecked Sendable {
    private let fileUrl: URL
    private let lock = NSLock()
    private var shortcuts: [OwnerShortcut]

    init(folder: StorageFolder) {
        fileUrl = folder.fileUrl(.shortcuts)
        shortcuts = Self.findStored(at: fileUrl) ?? []
    }

    func list() -> [OwnerShortcut] {
        lock.withLock { shortcuts }
    }

    func save(_ next: [OwnerShortcut]) {
        lock.withLock {
            shortcuts = next
            do {
                let data = try JSONEncoder().encode(next)
                try data.write(to: fileUrl, options: [.atomic, StorageNames.dataWriteProtection])
            } catch {
                AppLog.record(.shortcutsWriteFailed)
            }
        }
    }

    private static func findStored(at url: URL) -> [OwnerShortcut]? {
        guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else {
            return nil
        }
        do {
            return try JSONDecoder().decode([OwnerShortcut].self, from: Data(contentsOf: url))
        } catch {
            AppLog.record(.shortcutsUnreadable)
            return nil
        }
    }
}
