public struct HistoryRow: Identifiable, Sendable, Equatable {
    public let id: Int
    public let event: ConnectionEvent

    public init(id: Int, event: ConnectionEvent) {
        self.id = id
        self.event = event
    }
}
