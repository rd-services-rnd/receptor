import Foundation
import ReceptorProtocol

public struct GatewayUsageLimit: Equatable, Hashable, Sendable {
    private static let limitKey = "limit"
    private static let usedKey = "used"
    private static let allowedKey = "allowed"
    private static let resetsInSecondsKey = "resetsInSeconds"

    public let limit: GatewayUsageLimitName
    public let used: Int64
    public let allowed: Int64
    public let resetsInSeconds: Int64

    public init(limit: GatewayUsageLimitName, used: Int64, allowed: Int64, resetsInSeconds: Int64) {
        self.limit = limit
        self.used = used
        self.allowed = allowed
        self.resetsInSeconds = resetsInSeconds
    }

    public static func find(fields: [String: JsonValue]) -> GatewayUsageLimit? {
        guard let limitName = fields[limitKey]?.stringValue,
              let limit = GatewayUsageLimitName.find(limitName),
              let used = findNonNegativeCount(fields[usedKey]),
              let allowed = findNonNegativeCount(fields[allowedKey]),
              let resetsInSeconds = findNonNegativeCount(fields[resetsInSecondsKey]) else {
            return nil
        }
        return GatewayUsageLimit(limit: limit, used: used, allowed: allowed, resetsInSeconds: resetsInSeconds)
    }

    public func toWire() -> [String: JsonValue] {
        [
            Self.limitKey: .string(limit.wireName),
            Self.usedKey: .int(used),
            Self.allowedKey: .int(allowed),
            Self.resetsInSecondsKey: .int(resetsInSeconds),
        ]
    }

    private static func findNonNegativeCount(_ value: JsonValue?) -> Int64? {
        guard let number = value?.int64Value, number >= 0 else {
            return nil
        }
        return number
    }
}
