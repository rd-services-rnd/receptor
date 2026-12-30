import Foundation

struct EarlierInstall {
    let folder: StorageFolder
    var keychain = KeychainStore()

    func clear() throws {
        guard try folder.isEmpty() else {
            return
        }
        for key in KeychainKey.allCases {
            try keychain.delete(key)
        }
        try Data().write(to: folder.fileUrl(.installed), options: [.atomic, StorageNames.dataWriteProtection])
    }
}
