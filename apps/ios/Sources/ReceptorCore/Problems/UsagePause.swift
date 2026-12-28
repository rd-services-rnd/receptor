import ReceptorProtocol

public struct UsagePause: Codable, Equatable, Sendable {
    static let longestResetSeconds: Int64 = 31 * 24 * 60 * 60
    private static let millisecondsPerSecond: Int64 = 1000

    public let limit: GatewayUsageLimitName
    public let resetAtMs: Int64

    public init(limit: GatewayUsageLimitName, resetAtMs: Int64) {
        self.limit = limit
        self.resetAtMs = resetAtMs
    }

    public static func find(_ reported: GatewayUsageLimit, nowMs: Int64) -> UsagePause? {
        guard (0...longestResetSeconds).contains(reported.resetsInSeconds) else {
            return nil
        }
        return UsagePause(limit: reported.limit, resetAtMs: nowMs + reported.resetsInSeconds * millisecondsPerSecond)
    }

    public func isActive(nowMs: Int64) -> Bool {
        nowMs < resetAtMs
    }

    public var problem: OwnerProblem {
        OwnerProblem(.usageLimit, subject: limit.wireName)
    }
}
