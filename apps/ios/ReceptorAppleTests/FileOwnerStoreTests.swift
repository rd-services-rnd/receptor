import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct FileOwnerStoreTests {
    @Test func savedStateSurvivesReload() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let paused = OwnerFixture.buildState(pause: .paused(atMs: 5))

        #expect(FileOwnerStore(folder: temporary.folder).save(paused))

        #expect(FileOwnerStore(folder: temporary.folder).find() == paused)
    }

    @Test func anUndecodableFileIsMovedAsideAndKept() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let stored = Data("not json".utf8)
        try stored.write(to: temporary.folder.fileUrl(.owner))

        let store = FileOwnerStore(folder: temporary.folder)

        #expect(store.find() == .initial)
        #expect(try Data(contentsOf: temporary.folder.fileUrl(.ownerUnreadable)) == stored)
        #expect(store.save(OwnerFixture.buildState()))
    }

    @Test func aSecondUndecodableFileIsNeverOverwritten() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let first = Data("first".utf8)
        let second = Data("second".utf8)
        try first.write(to: temporary.folder.fileUrl(.ownerUnreadable))
        try second.write(to: temporary.folder.fileUrl(.owner))

        let store = FileOwnerStore(folder: temporary.folder)

        #expect(!store.save(OwnerFixture.buildState()))
        #expect(store.find() == .initial)
        #expect(try Data(contentsOf: temporary.folder.fileUrl(.owner)) == second)
        #expect(try Data(contentsOf: temporary.folder.fileUrl(.ownerUnreadable)) == first)
    }

    @Test(arguments: ["owner-v5.json", "owner-v5-modes.json"])
    func aVersionFiveFileIsUpgradedExactlyOnce(name: String) throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let stored = try Self.loadOwnerVector(name)
        try stored.write(to: temporary.folder.fileUrl(.owner))

        let store = FileOwnerStore(folder: temporary.folder)

        #expect(!store.find().agents.isEmpty)
        #expect(store.find() == (try OwnerFile.parse(stored)))
        #expect(store.canSave)
        let upgraded = try Data(contentsOf: temporary.folder.fileUrl(.owner))
        #expect(try OwnerFile.findVersion(upgraded) == 6)
        #expect(try OwnerFile.parse(upgraded) == store.find())
        #expect(FileOwnerStore(folder: temporary.folder).find() == store.find())
        #expect(try Data(contentsOf: temporary.folder.fileUrl(.owner)) == upgraded)
    }

    @Test(arguments: [
        #"{"version":4,"state":{"hasFinishedWelcome":true}}"#,
        #"{"version":99,"state":{"later":true}}"#,
        #"{"hasFinishedWelcome":true}"#,
    ])
    func aFileOfAnyOtherVersionIsKeptInPlaceAndNeverOverwritten(text: String) throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let other = Data(text.utf8)
        try other.write(to: temporary.folder.fileUrl(.owner))

        let store = FileOwnerStore(folder: temporary.folder)

        #expect(store.find() == .initial)
        #expect(!store.save(OwnerFixture.buildState()))
        #expect(try Data(contentsOf: temporary.folder.fileUrl(.owner)) == other)
        #expect(!FileManager.default.fileExists(atPath: temporary.folder.fileUrl(.ownerUnreadable).path(percentEncoded: false)))
    }

    private static func loadOwnerVector(_ name: String) throws -> Data {
        let iosFolder = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
        return try Data(contentsOf: iosFolder.appending(path: "Tests/Vectors/owner/\(name)"))
    }
}
