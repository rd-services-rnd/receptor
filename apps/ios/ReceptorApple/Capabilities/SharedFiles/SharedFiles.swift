import Foundation
import ReceptorCore

struct SharedFiles: Sendable {
    let store: VersionedFileStore<SharedFilesState>
    let bookmarks: any FileBookmarks

    func listItems(connectionId: String) -> [SharedItem] {
        store.find().listItems(connectionId: connectionId)
    }

    func openItem(named name: String, connectionId: String) throws -> ScopedAccess {
        guard let item = store.find().findItem(named: name, connectionId: connectionId) else {
            throw FileReachText.buildOutOfReach(SharedItem.rootName + "/" + name)
        }
        guard let access = open(item) else {
            throw FileReachText.buildMissing(item.agentPath)
        }
        return access
    }

    func open(_ item: SharedItem) -> ScopedAccess? {
        let resolved = bookmarks.resolve(item.bookmark)
        let access = resolved.flatMap { ScopedAccess.open($0.url) }
        let facts = resolved.map { resolved in
            BookmarkFacts(
                isStale: resolved.isStale,
                hasAccess: access != nil,
                exists: CloudFiles.exists(resolved.url),
                pathComponents: resolved.url.pathComponents
            )
        }
        switch BookmarkDecision.decide(facts) {
        case .use:
            return access
        case .renew:
            renew(item, access: access)
            return access
        case .missing:
            AppLog.record(.sharedItemMissing)
            access?.end()
            return nil
        }
    }

    func pick(_ url: URL) -> PickedItem? {
        guard let access = ScopedAccess.open(url) else {
            AppLog.record(.pickedItemNotOpened)
            return nil
        }
        defer { access.end() }
        guard let bookmark = bookmarks.build(url) else {
            return nil
        }
        return PickedItem(
            name: url.lastPathComponent,
            isFolder: LocalFile.isFolder(url),
            bookmark: bookmark,
            knownItemId: findItemId(at: url)
        )
    }

    private func findItemId(at url: URL) -> String? {
        let place = Self.toPlace(url)
        return store.find().items.first { item in
            bookmarks.resolve(item.bookmark).map { Self.toPlace($0.url) } == place
        }?.id
    }

    private static func toPlace(_ url: URL) -> [String] {
        url.resolvingSymlinksInPath().standardizedFileURL.pathComponents
    }

    private func renew(_ item: SharedItem, access: ScopedAccess?) {
        guard let access, let bookmark = bookmarks.build(access.url) else {
            return
        }
        _ = store.change { state in (state.renewing(itemId: item.id, bookmark: bookmark), ()) }
    }
}
