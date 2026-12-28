import Foundation

public struct FileVersion: Codable, Sendable, Equatable {
    public let sizeBytes: Int64
    public let modifiedMs: Int64?

    public init(sizeBytes: Int64, modifiedMs: Int64?) {
        self.sizeBytes = sizeBytes
        self.modifiedMs = modifiedMs
    }

    public func hasChanged(since recorded: FileVersion) -> Bool {
        guard sizeBytes == recorded.sizeBytes else {
            return true
        }
        return recorded.modifiedMs != nil && recorded.modifiedMs != modifiedMs
    }
}

public struct FileLink: AgentLink, Codable, Sendable, Equatable {
    public static let idLength = 8
    public static let tokenBytes = 24
    public static let shareKind = "share"

    public let token: String
    public let connectionId: String
    public let path: String
    public let name: String
    public let version: FileVersion
    public let expiresAtMs: Int64
    public let isOnce: Bool

    public init(
        token: String,
        connectionId: String,
        path: String,
        name: String,
        version: FileVersion,
        expiresAtMs: Int64,
        isOnce: Bool
    ) {
        self.token = token
        self.connectionId = connectionId
        self.path = path
        self.name = name
        self.version = version
        self.expiresAtMs = expiresAtMs
        self.isOnce = isOnce
    }

    public func buildUrl(origin: String, route: GatewayRoute) -> String {
        origin + FileLinkRoute.downloadPrefix + "/" + route.buildRouted(token) + "/" + PathSegment.encode(name)
    }

    public static func formatTime(_ ms: Int64) -> String {
        Date(timeIntervalSince1970: Double(ms / 1000)).formatted(.iso8601)
    }
}
