public enum SignInProgress: Equatable, Sendable {
    case approved
    case signedIn
    case connected
}

public enum SignInCompletion: Equatable, Sendable {
    case finished
    case waiting(checkAgainInMs: Int64)
    case unfinished

    public static let reportWaitMs: Int64 = 20_000

    public static func decide(_ progress: SignInProgress, approvedAtMs: Int64, returnedAtMs: Int64, nowMs: Int64) -> Self {
        let codeEndsAtMs = approvedAtMs + AuthServer.codeTtlMs
        let endsAtMs = switch progress {
        case .connected: Int64.max
        case .signedIn: max(codeEndsAtMs, returnedAtMs + reportWaitMs)
        case .approved: codeEndsAtMs
        }
        guard progress != .connected else { return .finished }
        return nowMs > endsAtMs ? .unfinished : .waiting(checkAgainInMs: endsAtMs - nowMs + 1)
    }
}
