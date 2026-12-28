import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct PhotoCopiesTests {
    private static let photoId = "AB12-CD/L0/001"

    private func build(_ fixture: SharedFilesFixture, nowMs: Int64) -> PhotoCopies {
        PhotoCopies(folder: fixture.getUrl("sends"), clock: FixedClock(nowValueMs: nowMs))
    }

    private func finishCopy(_ copies: PhotoCopies) throws -> PhotoCopies.Target {
        let target = copies.buildTarget(id: Self.photoId, editedMs: 5, name: "IMG/1.HEIC")
        let part = try copies.createPart(target)
        try Data("pixels".utf8).write(to: part)
        try copies.finish(target, part: part)
        return target
    }

    private func buildLink(version: FileVersion) -> FileLink {
        FileLink(
            token: String(repeating: "t", count: 32),
            connectionId: "c1",
            path: FilesShareSource.photosPrefix + Self.photoId,
            name: "IMG_1.HEIC",
            version: version,
            expiresAtMs: .max,
            isOnce: false
        )
    }

    @Test func aHalfWrittenCopyIsNeverFound() throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        let copies = build(fixture, nowMs: SharedFilesFixture.nowMs)
        let target = copies.buildTarget(id: Self.photoId, editedMs: 5, name: "a.heic")
        let part = try copies.createPart(target)
        try Data("pix".utf8).write(to: part)

        #expect(!copies.isFinished(target))
        #expect(copies.find(id: Self.photoId, version: try LocalFile.readVersion(part)) == nil)
    }

    @Test func aFinishedCopyIsFoundOnlyByItsOwnVersion() throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        let copies = build(fixture, nowMs: SharedFilesFixture.nowMs)
        let target = try finishCopy(copies)
        let version = try LocalFile.readVersion(target.url)

        #expect(target.url.lastPathComponent == "IMG_1.HEIC")
        #expect(copies.find(id: Self.photoId, version: version)?.lastPathComponent == "IMG_1.HEIC")
        #expect(copies.find(id: Self.photoId, version: FileVersion(sizeBytes: 1, modifiedMs: 1)) == nil)
    }

    @Test func anOldCopyGoesOnceNoLinkNeedsIt() throws {
        let fixture = try SharedFilesFixture()
        defer { fixture.delete() }
        let target = try finishCopy(build(fixture, nowMs: 0))
        let version = try LocalFile.readVersion(target.url)
        let madeMs = try #require(version.modifiedMs)
        let early = build(fixture, nowMs: madeMs + PhotoCopies.unlinkedKeepMs / 2)
        let late = build(fixture, nowMs: madeMs + PhotoCopies.unlinkedKeepMs * 2)

        early.removeUnused(keeping: [])
        #expect(late.isFinished(target))
        late.removeUnused(keeping: [buildLink(version: version)])
        #expect(late.isFinished(target))
        late.removeUnused(keeping: [])
        #expect(!late.isFinished(target))
    }
}
