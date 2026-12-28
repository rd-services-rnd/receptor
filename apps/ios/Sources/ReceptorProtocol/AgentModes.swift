import Foundation

public enum AgentMode: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case askMeFirst = "ask_me_first"
    case readOnly = "read_only"
    case careful = "careful"
    case trusted = "trusted"
    case autopilot = "autopilot"
    case fullAccess = "full_access"

    public var key: String {
        rawValue
    }

    public static func find(_ key: String) -> AgentMode? {
        AgentMode(rawValue: key)
    }
}

public enum AgentModeChoice: Codable, Sendable, Equatable, Hashable {
    case named(AgentMode)
    case custom

    public static let customKey = "custom"
    public static let statusKey = "mode"

    public var key: String {
        switch self {
        case .named(let mode): mode.rawValue
        case .custom: Self.customKey
        }
    }

    public static func find(_ key: String) -> AgentModeChoice? {
        if key == customKey {
            return .custom
        }
        return AgentMode.find(key).map(AgentModeChoice.named)
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = try container.decode(String.self)
        guard let choice = Self.find(raw) else {
            throw DecodingError.dataCorruptedError(
                in: container,
                debugDescription: "Unknown agent mode choice: \(raw)"
            )
        }
        self = choice
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(key)
    }
}

public enum CodeAccess: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case none = "none"
    case offline = "offline"
    case online = "online"

    public static let statusKey = "code"

    public var runsCode: Bool {
        self != .none
    }

    public var execMode: ExecMode {
        runsCode ? .shell : .receptor
    }

    public func isNarrowerOrEqual(to other: CodeAccess) -> Bool {
        rank <= other.rank
    }

    public static func narrowest(_ first: CodeAccess, _ second: CodeAccess) -> CodeAccess {
        first.isNarrowerOrEqual(to: second) ? first : second
    }

    public static func find(_ key: String) -> CodeAccess? {
        CodeAccess(rawValue: key)
    }

    private var rank: Int {
        switch self {
        case .none: 0
        case .offline: 1
        case .online: 2
        }
    }
}

public enum InternetAccess: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case off = "off"
    case allowedSites = "allowed_sites"
    case anySite = "any_site"

    public static let statusKey = "internet"

    public func isNarrowerOrEqual(to other: InternetAccess) -> Bool {
        rank <= other.rank
    }

    public func isLowerThan(_ other: InternetAccess) -> Bool {
        rank < other.rank
    }

    public static func narrowest(_ first: InternetAccess, _ second: InternetAccess) -> InternetAccess {
        first.isNarrowerOrEqual(to: second) ? first : second
    }

    public static func find(_ key: String) -> InternetAccess? {
        InternetAccess(rawValue: key)
    }

    private var rank: Int {
        switch self {
        case .off: 0
        case .allowedSites: 1
        case .anySite: 2
        }
    }
}

public enum MessagingAsking: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case always = "always"
    case afterReading = "after_reading"
    case never = "never"

    public func isNarrowerOrEqual(to other: MessagingAsking) -> Bool {
        rank <= other.rank
    }

    public static func narrowest(_ first: MessagingAsking, _ second: MessagingAsking) -> MessagingAsking {
        first.isNarrowerOrEqual(to: second) ? first : second
    }

    public static func find(_ key: String) -> MessagingAsking? {
        MessagingAsking(rawValue: key)
    }

    private var rank: Int {
        switch self {
        case .always: 0
        case .afterReading: 1
        case .never: 2
        }
    }
}

public struct AgentModesDocument: Codable, Sendable, Equatable {
    public let modes: [String]
    public let custom: String
    public let code: [String]
    public let internet: [String]
    public let statusKeys: [String: String]

    public init(
        modes: [String],
        custom: String,
        code: [String],
        internet: [String],
        statusKeys: [String: String]
    ) {
        self.modes = modes
        self.custom = custom
        self.code = code
        self.internet = internet
        self.statusKeys = statusKeys
    }
}
