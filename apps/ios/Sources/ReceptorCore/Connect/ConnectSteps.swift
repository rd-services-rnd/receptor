public struct ConnectSteps: Equatable, Sendable {
    public let beforeValue: [String]
    public let afterValue: [String]

    static let none = ConnectSteps(beforeValue: [], afterValue: [])
    static let finishInBrowser = "Finish in your browser, then come back to Receptor."
    static let finishOnComputer = "Finish on your computer"
    static let matchNumber = "A Receptor page will open. When it shows a number, come back here."

    public init(beforeValue: [String], afterValue: [String]) {
        self.beforeValue = beforeValue
        self.afterValue = afterValue
    }

    public var isNumbered: Bool {
        beforeValue.count + afterValue.count > 1
    }
}
