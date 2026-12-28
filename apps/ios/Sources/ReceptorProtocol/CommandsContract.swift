import Foundation

public enum CommandTier: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case metadata = "METADATA"
    case read = "READ"
    case act = "ACT"
    case outbound = "OUTBOUND"

    public var level: Int {
        switch self {
        case .metadata: 0
        case .read: 1
        case .act: 2
        case .outbound: 3
        }
    }

    public var label: String {
        switch self {
        case .metadata: "metadata"
        case .read: "read"
        case .act: "act locally"
        case .outbound: "outbound or irreversible"
        }
    }

    public var wireName: String {
        rawValue
    }

    public static func find(wireName: String) -> CommandTier? {
        CommandTier(rawValue: wireName)
    }
}

public enum CommandPlatform: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case android = "android"
    case ios = "ios"
    case relay = "relay"

    public static func find(_ key: String) -> CommandPlatform? {
        CommandPlatform(rawValue: key)
    }
}

public enum CommandRunLocation: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case shell = "shell"
    case relay = "relay"

    public static func find(_ key: String) -> CommandRunLocation? {
        CommandRunLocation(rawValue: key)
    }
}

public struct CommandContract: Codable, Sendable, Equatable {
    public let name: String
    public let tier: CommandTier
    public let asks: Bool
    public let platforms: [CommandPlatform]
    public let runsIn: CommandRunLocation?
    public let omittedOutputFields: [String]?
    public let pausedOutputFields: [String: Bool]?
    public let flags: [String: Bool]

    public init(
        name: String,
        tier: CommandTier,
        asks: Bool,
        platforms: [CommandPlatform],
        runsIn: CommandRunLocation? = nil,
        omittedOutputFields: [String]? = nil,
        pausedOutputFields: [String: Bool]? = nil,
        flags: [String: Bool]
    ) {
        self.name = name
        self.tier = tier
        self.asks = asks
        self.platforms = platforms
        self.runsIn = runsIn
        self.omittedOutputFields = omittedOutputFields
        self.pausedOutputFields = pausedOutputFields
        self.flags = flags
    }
}

public struct ConnectionRecordsContract: Codable, Sendable, Equatable {
    public let own: [String]
    public let sharedAndOwn: [String]
    public let storedColumns: [String]
    public let storedKeys: [String]
    public let geofenceIntentKey: String
    public let triggerResultRunKey: String
    public let healthWriteForeignIdReason: String

    public init(
        own: [String],
        sharedAndOwn: [String],
        storedColumns: [String],
        storedKeys: [String],
        geofenceIntentKey: String,
        triggerResultRunKey: String,
        healthWriteForeignIdReason: String
    ) {
        self.own = own
        self.sharedAndOwn = sharedAndOwn
        self.storedColumns = storedColumns
        self.storedKeys = storedKeys
        self.geofenceIntentKey = geofenceIntentKey
        self.triggerResultRunKey = triggerResultRunKey
        self.healthWriteForeignIdReason = healthWriteForeignIdReason
    }
}

public struct CommandsDocument: Codable, Sendable, Equatable {
    public let groups: [String]
    public let shellLocalGrantCheck: String
    public let connectionRecords: ConnectionRecordsContract
    public let commands: [CommandContract]

    public init(
        groups: [String],
        shellLocalGrantCheck: String,
        connectionRecords: ConnectionRecordsContract,
        commands: [CommandContract]
    ) {
        self.groups = groups
        self.shellLocalGrantCheck = shellLocalGrantCheck
        self.connectionRecords = connectionRecords
        self.commands = commands
    }
}

public enum CommandConstants {
    public static let groups: [String] = [
        "status", "audit", "perms", "skill", "doctor", "files", "job",
        "content", "contacts", "calendar", "notif", "media", "cam", "photos", "loc", "sensor", "usage", "health", "screen",
        "app", "sms", "call", "tel", "events", "trigger", "batch", "update",
    ]
    public static let shellLocalGrantCheck = "check_local"
    public static let jobGroup = "job"
    public static let statusCommand = "status"
    public static let statusPausedField = "paused"
    public static let healthWriteForeignIdReason = RefusalReason.notFound
}
