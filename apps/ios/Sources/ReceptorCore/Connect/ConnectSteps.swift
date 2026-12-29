public struct ConnectSteps: Equatable, Sendable {
    public let beforeValue: [String]
    public let afterValue: [String]

    static let none = ConnectSteps(beforeValue: [], afterValue: [])

    public init(beforeValue: [String], afterValue: [String]) {
        self.beforeValue = beforeValue
        self.afterValue = afterValue
    }

    public var isNumbered: Bool {
        beforeValue.count + afterValue.count > 1
    }
}
