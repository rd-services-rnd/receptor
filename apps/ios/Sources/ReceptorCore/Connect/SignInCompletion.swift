public enum SignInCompletion: Equatable, Sendable {
    case finished
    case waiting(checkAgainInMs: Int64)
    case unfinished

    public static func decide(isSignedIn: Bool, approvedAtMs: Int64, nowMs: Int64) -> Self {
        if isSignedIn {
            return .finished
        }
        let codeLeftMs = approvedAtMs + AuthServer.codeTtlMs - nowMs
        return codeLeftMs < 0 ? .unfinished : .waiting(checkAgainInMs: codeLeftMs + 1)
    }
}
