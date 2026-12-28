public struct AgentShare: Sendable, Equatable {
    public let connectionId: String
    public let name: String
    public let isOn: Bool

    public init(connectionId: String, name: String, isOn: Bool) {
        self.connectionId = connectionId
        self.name = name
        self.isOn = isOn
    }
}
