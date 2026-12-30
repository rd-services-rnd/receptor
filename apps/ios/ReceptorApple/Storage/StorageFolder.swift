import Foundation

struct StorageFolder: Sendable {
    let url: URL

    init(url: URL) {
        self.url = url
    }

    func fileUrl(_ name: StorageFileName) -> URL {
        url.appending(path: name.rawValue, directoryHint: .notDirectory)
    }

    func isEmpty(fileManager: FileManager = .default) throws -> Bool {
        try fileManager.contentsOfDirectory(atPath: url.path(percentEncoded: false)).isEmpty
    }

    static func createDefault(fileManager: FileManager = .default) throws -> StorageFolder {
        let root = fileManager.containerURL(forSecurityApplicationGroupIdentifier: StorageNames.appGroup)
            ?? URL.applicationSupportDirectory
        return try create(in: root, fileManager: fileManager)
    }

    static func create(in root: URL, fileManager: FileManager = .default) throws -> StorageFolder {
        let folder = root.appending(path: StorageNames.folderName, directoryHint: .isDirectory)
        try fileManager.createDirectory(
            at: folder,
            withIntermediateDirectories: true,
            attributes: [.protectionKey: StorageNames.fileProtection]
        )
        return StorageFolder(url: folder)
    }
}
