public struct ReconnectSteps: Equatable, Sendable {
    public let steps: [String]
    public let note: String?

    public init(steps: [String], note: String? = nil) {
        self.steps = steps
        self.note = note
    }
}
