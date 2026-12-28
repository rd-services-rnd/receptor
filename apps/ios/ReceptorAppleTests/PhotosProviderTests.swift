import Foundation
import ReceptorCore
import Testing
@testable import Receptor

final class FakePhotosSource: PhotosSource, @unchecked Sendable {
    let access: FakeAccess
    let images: [String: Data]
    private(set) var asked: PhotoQuery?

    init(access: FakeAccess = FakeAccess(.granted), images: [String: Data] = [:]) {
        self.access = access
        self.images = images
    }

    func findAccess() -> IosAccess { access.find() }
    func askAccess() async -> IosAccess { access.ask() }
    func listAlbums() -> [PhotoAlbum] { [PhotoAlbum(id: "AL/1", title: "Trips", count: 12, kind: .album)] }

    func search(_ query: PhotoQuery) -> [PhotoAsset]? {
        asked = query
        guard query.albumId == nil || query.albumId == "AL/1" else {
            return nil
        }
        return [PhotoAsset(id: "P/1", timeMs: 1_765_738_800_000, width: 4032, height: 3024, kind: .live, isFavourite: true)]
    }

    func loadImageData(id: String) async -> Data? {
        images[id]
    }
}

struct PhotosProviderTests {
    @Test func albumsShowTitleCountAndKind() async throws {
        let provider = PhotosProvider(source: FakePhotosSource(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "photos albums --json")

        #expect(outcome == .ok("{\"id\":\"AL/1\",\"title\":\"Trips\",\"count\":12,\"kind\":\"album\"}\n"))
    }

    @Test func searchPassesDatesAlbumAndLimit() async throws {
        let source = FakePhotosSource()
        let provider = PhotosProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "photos search --album AL/1 --since 1d --until 2026-01-01 --limit 5 --json")

        #expect(source.asked == PhotoQuery(albumId: "AL/1", sinceMs: CapabilityFixture.nowMs - 86_400_000, untilMs: 1_767_225_600_000, limit: 5))
        #expect(outcome == .ok(
            "{\"id\":\"P/1\",\"time\":\"2025-12-14T19:00:00Z\",\"width\":4032,\"height\":3024,\"kind\":\"live\",\"favourite\":true}\n"
        ))
    }

    @Test func anUnknownAlbumIsNotFound() async throws {
        let provider = PhotosProvider(source: FakePhotosSource(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "photos search --album nope")

        #expect(outcome.output.hasPrefix("receptor: not-found: No album with id nope."))
    }

    @Test func getSavesAResizedJpegUnderOutAndSaysWhere() async throws {
        let files = MemoryOutputFiles()
        let source = FakePhotosSource(images: ["P/1": TestImages.buildPng(width: 4096, height: 1024)])
        let provider = PhotosProvider(source: source, environment: CapabilityFixture.buildEnvironment(files: files))

        let outcome = try await CapabilityFixture.run(provider, "photos get P/1 --json")

        let saved = try #require(files.find("out/photos/P_1.jpg"))
        #expect(saved.starts(with: [0xff, 0xd8, 0xff]))
        #expect(outcome.subject == ActivitySubject(item: .photo(id: "P/1", copyPath: "out/photos/P_1.jpg")))
        #expect(outcome.output == "{\"id\":\"P/1\",\"path\":\"out/photos/P_1.jpg\",\"width\":2048,\"height\":512,\"size_bytes\":\(saved.count)}\n")
    }

    @Test func getOfAnUnknownPhotoIsNotFound() async throws {
        let provider = PhotosProvider(source: FakePhotosSource(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "photos get nope")

        #expect(outcome.output.hasPrefix("receptor: not-found: No photo with id nope."))
    }
}
