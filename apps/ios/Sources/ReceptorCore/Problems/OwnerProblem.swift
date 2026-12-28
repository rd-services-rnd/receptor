public enum ProblemConcern: String, CaseIterable, Sendable, Equatable, Hashable {
    case phoneNotLinked = "phone_not_linked"
    case agentSignedOut = "agent_signed_out"
    case iosAccessOff = "ios_access_off"
    case activityChanged = "activity_changed"
    case usageLimit = "usage_limit"

    public var key: String {
        rawValue
    }
}

public struct OwnerProblem: Equatable, Hashable, Sendable {
    public let concern: ProblemConcern
    public let subject: String

    public init(_ concern: ProblemConcern, subject: String = "") {
        self.concern = concern
        self.subject = subject
    }
}
