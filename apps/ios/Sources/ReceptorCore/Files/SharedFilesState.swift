import Foundation

public enum FileRequestDecision: Sendable, Equatable {
    case ask
    case waiting(FileRequest)
    case shared(SharedItem)
    case busy
    case declined
}

public struct SharedFilesState: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = SharedFilesState(items: [], requests: [])

    public let items: [SharedItem]
    public let requests: [FileRequest]

    public init(items: [SharedItem], requests: [FileRequest]) {
        self.items = items
        self.requests = requests
    }

    public func findItem(id: String) -> SharedItem? {
        items.first { $0.id == id }
    }

    public func findItem(named name: String, connectionId: String) -> SharedItem? {
        listItems(connectionId: connectionId).first { $0.name == name }
    }

    public func listItems(connectionId: String) -> [SharedItem] {
        items.filter { $0.isShared(with: connectionId) }
    }

    public func listOpenRequests(nowMs: Int64) -> [FileRequest] {
        requests.filter { $0.isOpen(nowMs: nowMs) }
    }

    public func decideRequest(_ words: RequestWords, connectionId: String, nowMs: Int64) -> FileRequestDecision {
        let own = requests.filter { $0.connectionId == connectionId }
        if let open = own.first(where: { $0.isOpen(nowMs: nowMs) }) {
            return open.words.isSame(as: words) ? .waiting(open) : .busy
        }
        if own.contains(where: { $0.isQuieting(nowMs: nowMs) }) {
            return .declined
        }
        for request in own.reversed() where request.words.isSame(as: words) {
            if case .shared(let itemId) = request.answer, let item = findItem(id: itemId), item.isShared(with: connectionId) {
                return .shared(item)
            }
        }
        return .ask
    }

    public func adding(_ request: FileRequest, nowMs: Int64) -> SharedFilesState {
        let kept = requests.filter { nowMs < $0.expiresAtMs || $0.isQuieting(nowMs: nowMs) }
        return SharedFilesState(items: items, requests: kept + [request])
    }

    public func declining(requestId: String, atMs: Int64) -> SharedFilesState {
        answering(requestId, .declined, atMs: atMs)
    }

    public func sharing(_ picked: PickedItem, id: String, connectionIds: [String]) -> SharedFilesState {
        if let known = picked.knownItemId.flatMap(findItem(id:)) {
            return replacing(known.with(bookmark: picked.bookmark, connectionIds: known.connectionIds + connectionIds))
        }
        let item = SharedItem(
            id: id,
            name: SharedItem.buildName(picked.name, taken: items.map(\.name)),
            isFolder: picked.isFolder,
            bookmark: picked.bookmark,
            connectionIds: connectionIds
        )
        return SharedFilesState(items: items + [item], requests: requests)
    }

    public func sharing(_ picked: PickedItem, id: String, forRequest request: FileRequest, atMs: Int64) -> SharedFilesState {
        let itemId = picked.knownItemId.flatMap(findItem(id:))?.id ?? id
        return sharing(picked, id: id, connectionIds: [request.connectionId])
            .answering(request.id, .shared(itemId: itemId), atMs: atMs)
    }

    public func setting(itemId: String, connectionId: String, isShared: Bool) -> SharedFilesState {
        guard let item = findItem(id: itemId) else {
            return self
        }
        let others = item.connectionIds.filter { $0 != connectionId }
        return replacing(item.with(connectionIds: isShared ? others + [connectionId] : others))
    }

    public func choosing(itemIds: Set<String>, connectionId: String) -> SharedFilesState {
        items.reduce(self) { $0.setting(itemId: $1.id, connectionId: connectionId, isShared: itemIds.contains($1.id)) }
    }

    public func renewing(itemId: String, bookmark: Data) -> SharedFilesState {
        findItem(id: itemId).map { replacing($0.with(bookmark: bookmark)) } ?? self
    }

    public func removing(itemId: String) -> SharedFilesState {
        SharedFilesState(items: items.filter { $0.id != itemId }, requests: requests)
    }

    public func removing(connectionId: String) -> SharedFilesState {
        SharedFilesState(
            items: items.map { item in item.with(connectionIds: item.connectionIds.filter { $0 != connectionId }) },
            requests: requests.filter { $0.connectionId != connectionId }
        )
    }

    private func replacing(_ item: SharedItem) -> SharedFilesState {
        SharedFilesState(items: items.map { $0.id == item.id ? item : $0 }, requests: requests)
    }

    private func answering(_ requestId: String, _ answer: FileRequestAnswer, atMs: Int64) -> SharedFilesState {
        SharedFilesState(
            items: items,
            requests: requests.map { $0.id == requestId ? $0.answering(answer, atMs: atMs) : $0 }
        )
    }
}
