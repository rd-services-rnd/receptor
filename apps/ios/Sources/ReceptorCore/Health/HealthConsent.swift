import Foundation

public struct HealthConsent: Codable, Sendable, Equatable, Hashable {
    public static let currentVersion = 3

    public let version: Int
    public let atMs: Int64

    public init(version: Int = Self.currentVersion, atMs: Int64) {
        self.version = version
        self.atMs = atMs
    }

    public var isCurrent: Bool {
        version == Self.currentVersion
    }
}
