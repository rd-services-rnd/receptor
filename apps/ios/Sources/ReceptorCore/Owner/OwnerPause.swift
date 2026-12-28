import Foundation

public enum OwnerPause: Codable, Sendable, Equatable, Hashable {
    case on
    case paused(atMs: Int64)

    public var isPaused: Bool {
        if case .paused = self {
            return true
        }
        return false
    }
}
