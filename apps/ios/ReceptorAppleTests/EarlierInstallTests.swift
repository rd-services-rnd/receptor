import Foundation
import Testing
@testable import Receptor

@Suite(.serialized) struct EarlierInstallTests {
    private let keychain = KeychainStore(service: "app.receptor.ios.tests.\(UUID().uuidString)")

    @Test func anAppInstalledAgainStartsWithNothingFromBefore() throws {
        let temporary = try TemporaryFolder()
        defer { cleanUp(temporary) }
        try saveEveryItem()

        try EarlierInstall(folder: temporary.folder, keychain: keychain).clear()

        #expect(try listSavedKeys().isEmpty)
    }

    @Test(arguments: [StorageFileName.owner, .status, .oauth, .sharing])
    func anUpdateKeepsTheAccountAndTheLink(name: StorageFileName) throws {
        let temporary = try TemporaryFolder()
        defer { cleanUp(temporary) }
        try Data("{}".utf8).write(to: temporary.folder.fileUrl(name))
        try saveEveryItem()

        try EarlierInstall(folder: temporary.folder, keychain: keychain).clear()

        #expect(try listSavedKeys() == KeychainKey.allCases)
    }

    @Test func aSignInStartedOnTheFirstRunIsKeptOnTheNext() throws {
        let temporary = try TemporaryFolder()
        defer { cleanUp(temporary) }
        let earlierInstall = EarlierInstall(folder: temporary.folder, keychain: keychain)
        try earlierInstall.clear()
        try saveEveryItem()

        try earlierInstall.clear()

        #expect(try listSavedKeys() == KeychainKey.allCases)
    }

    private func saveEveryItem() throws {
        for key in KeychainKey.allCases {
            try keychain.save(Data(key.rawValue.utf8), for: key)
        }
    }

    private func listSavedKeys() throws -> [KeychainKey] {
        try KeychainKey.allCases.filter { try keychain.find($0) != nil }
    }

    private func cleanUp(_ temporary: TemporaryFolder) {
        temporary.delete()
        do {
            for key in KeychainKey.allCases {
                try keychain.delete(key)
            }
        } catch {
            Issue.record(error)
        }
    }
}
