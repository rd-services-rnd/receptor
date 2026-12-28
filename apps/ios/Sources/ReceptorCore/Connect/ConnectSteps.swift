public struct ConnectSteps: Equatable, Sendable {
    public let beforeValue: [String]
    public let afterValue: [String]

    public init(beforeValue: [String], afterValue: [String]) {
        self.beforeValue = beforeValue
        self.afterValue = afterValue
    }
}
