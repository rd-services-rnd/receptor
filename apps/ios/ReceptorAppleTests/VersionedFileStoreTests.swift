import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct VersionedFileStoreTests {
    private func getUrl(_ fixture: SharedFilesFixture, _ name: StorageFileName) -> URL {
        fixture.temporary.folder.fileUrl(name)
    }

    @Test func whatWasSavedIsReadBackByTheNextLaunch() throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        try fixture.write("one", at: "picked/a.txt")
        try fixture.share("picked/a.txt")

        let reopened = SharedFilesFixture.buildStore(fixture.temporary.folder)

        #expect(reopened.find() == fixture.shared.store.find())
        #expect(reopened.find().items.map(\.name) == ["a.txt"])
    }

    @Test func aFileFromANewerReceptorIsLeftAloneAndNotSavedOver() throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        let newer = Data(#"{"version":99,"content":{"future":true}}"#.utf8)
        try newer.write(to: getUrl(fixture, .sharedFiles))

        let store = SharedFilesFixture.buildStore(fixture.temporary.folder)

        #expect(store.find() == .empty)
        #expect(!store.save(.empty))
        #expect(try Data(contentsOf: getUrl(fixture, .sharedFiles)) == newer)
    }

    @Test func aDamagedFileIsKeptAsideAndSharingStillWorks() throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        let damaged = Data("not json".utf8)
        try damaged.write(to: getUrl(fixture, .sharedFiles))

        let store = SharedFilesFixture.buildStore(fixture.temporary.folder)

        #expect(store.find() == .empty)
        #expect(store.save(.empty))
        #expect(try Data(contentsOf: getUrl(fixture, .sharedFilesUnreadable)) == damaged)
    }
}
