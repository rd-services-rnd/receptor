import Foundation

public struct HealthOwners: Codable, Sendable, Equatable {
    public static let currentVersion = 1
    static let keyPrefix = "receptor-"

    public let version: Int
    private let connectionIdByKey: [String: String]

    private init(connectionIdByKey: [String: String]) {
        self.version = Self.currentVersion
        self.connectionIdByKey = connectionIdByKey
    }

    public static let none = HealthOwners(connectionIdByKey: [:])

    public static func buildKey(_ type: HealthType, id: String) -> String {
        keyPrefix + OAuthCrypto.sha256Hex("\(type.key)\n\(id)")
    }

    public func findOwner(_ key: String) -> String? {
        connectionIdByKey[key]
    }

    public func claiming(_ keys: [String], for connectionId: String) throws -> HealthOwners {
        guard keys.allSatisfy({ [nil, connectionId].contains(connectionIdByKey[$0]) }) else {
            throw Self.buildForeign()
        }
        return HealthOwners(connectionIdByKey: connectionIdByKey.merging(keys.map { ($0, connectionId) }) { _, new in new })
    }

    public func removing(_ keys: Set<String>) -> HealthOwners {
        HealthOwners(connectionIdByKey: connectionIdByKey.filter { !keys.contains($0.key) })
    }

    public func removing(connectionIds: Set<String>) -> HealthOwners {
        HealthOwners(connectionIdByKey: connectionIdByKey.filter { !connectionIds.contains($0.value) })
    }

    static func buildForeign() -> CommandFailure {
        Reasons.fail(.notFound, "That health record ID is unavailable. Choose a different ID.")
    }
}
