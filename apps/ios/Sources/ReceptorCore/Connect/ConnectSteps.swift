public struct ConnectSteps: Equatable, Sendable {
    public let beforeValue: [String]
    public let afterValue: [String]

    static let none = ConnectSteps(beforeValue: [], afterValue: [])
    public static let finishInBrowser = "Finish in your browser, then come back to Receptor."
    static let matchNumber = "Come back here when you see a number."

    public init(beforeValue: [String], afterValue: [String]) {
        self.beforeValue = beforeValue
        self.afterValue = afterValue
    }

    public var isNumbered: Bool {
        beforeValue.count + afterValue.count > 1
    }
}
