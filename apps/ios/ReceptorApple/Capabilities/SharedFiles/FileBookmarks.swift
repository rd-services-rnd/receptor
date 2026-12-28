import Foundation

struct ResolvedBookmark: Sendable {
    let url: URL
    let isStale: Bool
}

protocol FileBookmarks: Sendable {
    func build(_ url: URL) -> Data?
    func resolve(_ bookmark: Data) -> ResolvedBookmark?
}

struct SystemFileBookmarks: FileBookmarks {
    func build(_ url: URL) -> Data? {
        do {
            return try url.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil)
        } catch {
            AppLog.record(.bookmarkNotMade)
            return nil
        }
    }

    func resolve(_ bookmark: Data) -> ResolvedBookmark? {
        var isStale = false
        do {
            let url = try URL(resolvingBookmarkData: bookmark, options: [], relativeTo: nil, bookmarkDataIsStale: &isStale)
            return ResolvedBookmark(url: url, isStale: isStale)
        } catch {
            AppLog.record(.bookmarkNotResolved)
            return nil
        }
    }
}
