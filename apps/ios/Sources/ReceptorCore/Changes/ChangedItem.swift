public struct ChangedItem: Sendable, Hashable {
    public let noun: String
    public let id: String

    public init(noun: String, id: String) {
        self.noun = noun
        self.id = id
    }
}
