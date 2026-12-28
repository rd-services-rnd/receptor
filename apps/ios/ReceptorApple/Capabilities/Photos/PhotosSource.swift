import Foundation

enum PhotoAlbumKind: String, Sendable {
    case album = "album"
    case smart = "smart"
}

enum PhotoKind: String, Sendable {
    case photo = "photo"
    case live = "live"
    case video = "video"
    case other = "other"
}

struct PhotoAlbum: Sendable, Equatable {
    let id: String
    let title: String
    let count: Int
    let kind: PhotoAlbumKind
}

struct PhotoAsset: Sendable, Equatable {
    let id: String
    let timeMs: Int64?
    let width: Int
    let height: Int
    let kind: PhotoKind
    let isFavourite: Bool
}

struct PhotoQuery: Sendable, Equatable {
    let albumId: String?
    let sinceMs: Int64?
    let untilMs: Int64?
    let limit: Int
}

protocol PhotosSource: IosAccessSource {
    func listAlbums() -> [PhotoAlbum]
    func search(_ query: PhotoQuery) -> [PhotoAsset]?
    func loadImageData(id: String) async -> Data?
}
