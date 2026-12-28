public struct RemovedConnection: Sendable, Equatable {
    public let id: String
    public let name: String?
    public let hostedRef: ConnectionRef?

    public init(id: String, name: String?, hostedRef: ConnectionRef?) {
        self.id = id
        self.name = name
        self.hostedRef = hostedRef
    }
}

struct ConnectionRemover: Sendable {
    let store: any OAuthStore
    let onRemoved: @Sendable (RemovedConnection) -> Void

    @discardableResult
    func remove(id: String) -> RemovedConnection {
        let connection = store.findConnection(id: id)
        let removed = RemovedConnection(id: id, name: connection?.name, hostedRef: connection?.hostedRef)
        store.deleteConnection(id: id)
        onRemoved(removed)
        return removed
    }
}
