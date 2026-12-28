public enum AgentSignIn: Equatable, Sendable {
    case active
    case paused
    case signedOut

    public init(isSignedIn: Bool, isPaused: Bool) {
        self = !isSignedIn ? .signedOut : isPaused ? .paused : .active
    }

    public static func counts(_ agents: [Self]) -> Counts {
        var result = Counts()
        for status in agents {
            switch status {
            case .active: result.active += 1
            case .paused: result.paused += 1
            case .signedOut: result.signedOut += 1
            }
        }
        return result
    }

    public struct Counts: Equatable, Sendable {
        public fileprivate(set) var active = 0
        public fileprivate(set) var paused = 0
        public fileprivate(set) var signedOut = 0
    }
}

extension AuthServer {
    public func agentSignIn(_ id: String, isPaused: Bool) -> AgentSignIn {
        AgentSignIn(isSignedIn: isSignedIn(connectionId: id), isPaused: isPaused)
    }
}
