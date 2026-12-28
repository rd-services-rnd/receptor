public enum StatusGlance: Equatable, Sendable {
    case unknown
    case on(updatedAtMs: Int64, waitingRequests: Int)
    case paused(updatedAtMs: Int64)

    public static func build(_ snapshot: StatusSnapshot?, atMs: Int64) -> StatusGlance {
        guard let snapshot, atMs - snapshot.updatedAtMs < StatusSnapshot.staleAfterMs else {
            return .unknown
        }
        if snapshot.isPaused {
            return .paused(updatedAtMs: snapshot.updatedAtMs)
        }
        return .on(updatedAtMs: snapshot.updatedAtMs, waitingRequests: snapshot.countWaitingRequests(atMs: atMs))
    }
}
