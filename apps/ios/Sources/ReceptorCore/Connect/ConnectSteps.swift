public struct ConnectSteps: Equatable, Sendable {
    public let heading: String?
    public let beforeValue: [String]
    public let afterValue: [String]

    public init(heading: String? = nil, beforeValue: [String], afterValue: [String]) {
        self.heading = heading
        self.beforeValue = beforeValue
        self.afterValue = afterValue
    }
}
