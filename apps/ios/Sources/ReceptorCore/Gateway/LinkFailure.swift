public struct LinkFailure: Equatable, Sendable {
    public static let graceMs: Int64 = 5_000

    public let message: String
    public let sinceMs: Int64

    public init(message: String, sinceMs: Int64) {
        self.message = message
        self.sinceMs = sinceMs
    }

    public static func find(after previous: LinkFailure?, state: HostedLinkState, nowMs: Int64) -> LinkFailure? {
        switch state {
        case .failed(let message, _): LinkFailure(message: message, sinceMs: previous?.sinceMs ?? nowMs)
        case .off, .connecting: previous
        case .asleep, .givenUp: nil
        }
    }

    public func toGraceLeftMs(nowMs: Int64) -> Int64 {
        min(Self.graceMs, max(0, sinceMs + Self.graceMs - nowMs))
    }
}
