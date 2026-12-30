public enum SignInHandover: Equatable, Sendable {
    case collected
    case heldByRelay
    case ended
}

public enum SignInCompletion: Equatable, Sendable {
    case finished
    case waiting(checkAgainInMs: Int64)
    case waitingForRelay
    case unfinished

    public static func decide(_ handover: SignInHandover?, approvedAtMs: Int64, nowMs: Int64) -> Self {
        switch handover {
        case .collected: return .finished
        case .heldByRelay: return .waitingForRelay
        case .ended: return .unfinished
        case nil: break
        }
        let codeLeftMs = approvedAtMs + AuthServer.codeTtlMs - nowMs
        return codeLeftMs < 0 ? .unfinished : .waiting(checkAgainInMs: codeLeftMs + 1)
    }
}
