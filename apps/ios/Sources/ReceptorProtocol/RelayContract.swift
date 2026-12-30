import Foundation

public enum GatewayFrameSender: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case relay = "relay"
    case phone = "phone"
}

public enum GatewayFrameType: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case request = "req"
    case cancel = "cancel"
    case credit = "credit"
    case limit = "limit"
    case route = "route"
    case owner = "owner"
    case connectionReady = "connection_ready"
    case head = "head"
    case chunk = "chunk"
    case end = "end"
    case connectionEnded = "connection_ended"
    case connectionAwaited = "connection_awaited"

    public var wireName: String {
        rawValue
    }

    public var sender: GatewayFrameSender {
        switch self {
        case .request, .cancel, .credit, .limit, .route, .owner, .connectionReady:
            .relay
        case .head, .chunk, .end, .connectionEnded, .connectionAwaited:
            .phone
        }
    }

    public static func find(wireName: String) -> GatewayFrameType? {
        GatewayFrameType(rawValue: wireName)
    }
}

public enum GatewayBinaryFrameKind: Int, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case requestBody = 1
    case replyBody = 2

    public var wireName: String {
        switch self {
        case .requestBody: "requestBody"
        case .replyBody: "replyBody"
        }
    }

    public var sender: GatewayFrameSender {
        switch self {
        case .requestBody: .relay
        case .replyBody: .phone
        }
    }

    public var codeByte: UInt8 {
        UInt8(rawValue)
    }

    public static func find(code: Int) -> GatewayBinaryFrameKind? {
        GatewayBinaryFrameKind(rawValue: code)
    }
}

public struct GatewayBinaryFrameHeader: Sendable, Equatable {
    public static let kindBytes = 1
    public static let idBytes = 16
    public static let totalBytes = kindBytes + idBytes

    public let kind: GatewayBinaryFrameKind
    public let requestIdHex: String

    public init(kind: GatewayBinaryFrameKind, requestIdHex: String) {
        self.kind = kind
        self.requestIdHex = requestIdHex
    }
}

public enum GatewayUsageLimitName: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case requestsPerDay = "requests-per-day"
    case bytesPerMonth = "bytes-per-month"

    public var wireName: String {
        rawValue
    }

    public static func find(_ wireName: String) -> GatewayUsageLimitName? {
        GatewayUsageLimitName(rawValue: wireName)
    }
}

public struct HttpRoute: Codable, Sendable, Equatable, Hashable {
    public let method: String
    public let path: String

    public init(method: String, path: String) {
        self.method = method
        self.path = path
    }
}

public enum GatewayConstants {
    public static let frameField = "t"
    public static let requestBodyBytesField = "bodyBytes"
    public static let endFailedField = "failed"
    public static let ownerLinkedField = "linked"
    public static let routeReadyField = "connectionReady"
    public static let requestBodyMaxBytes = 4_194_304
    public static let replyWindowBytes = 1_048_576
    public static let bytesPerMegabyte = 1_000_000
    public static let uploadLimitText = "Uploads through the Receptor address can be up to {mb} MB."
    public static let requestHeaders: [String] = [
        "authorization",
        "accept",
        "content-type",
        "content-length",
        "mcp-protocol-version",
        "mcp-session-id",
        "mcp-method",
        "mcp-name",
    ]
    public static let phoneRoutes: [HttpRoute] = [
        HttpRoute(method: "POST", path: "/mcp"),
        HttpRoute(method: "GET", path: "/authorize"),
        HttpRoute(method: "GET", path: "/authorize/wait"),
        HttpRoute(method: "POST", path: "/token"),
        HttpRoute(method: "GET", path: "/activity"),
        HttpRoute(method: "GET", path: "/health"),
        HttpRoute(method: "POST", path: "/narrow"),
        HttpRoute(method: "GET", path: "/f/{token}/{name?}"),
        HttpRoute(method: "GET", path: "/u/{token}"),
        HttpRoute(method: "POST", path: "/u/{token}/{name?}"),
        HttpRoute(method: "PUT", path: "/u/{token}/{name?}"),
    ]
}

public enum RelayControlConstants {
    public static let phoneCalls: [HttpRoute] = [
        HttpRoute(method: "POST", path: "/v1/enrol"),
        HttpRoute(method: "GET", path: "/v1/phone"),
        HttpRoute(method: "DELETE", path: "/v1/phone"),
        HttpRoute(method: "POST", path: "/v1/phone/link-code"),
    ]
    public static let deletedCloseCode = 4002
    public static let phoneSocketHeaders: [String] = [
        "receptor-app-version",
        "receptor-device-name",
    ]
}

public enum NarrowingKind: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case pause = "pause"
    case revoke = "revoke"
    case disconnectAll = "disconnect_all"
    case pauseAgent = "pause_agent"
    case signOut = "sign_out"

    public var wireName: String {
        rawValue
    }

    public var requiresConnectionRef: Bool {
        switch self {
        case .pause, .disconnectAll: false
        case .revoke, .pauseAgent, .signOut: true
        }
    }

    public static func find(_ wireName: String) -> NarrowingKind? {
        NarrowingKind(rawValue: wireName)
    }
}

public enum NarrowingField: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case seq = "seq"
    case kind = "kind"
    case ref = "ref"
    case signature = "signature"

    public var wireName: String {
        rawValue
    }
}

public enum NarrowingResult: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case applied = "applied"
    case refused = "refused"

    public static let resultField = "result"

    public var wireName: String {
        rawValue
    }

    public static func find(_ wireName: String) -> NarrowingResult? {
        NarrowingResult(rawValue: wireName)
    }
}

public struct GatewayFrameContract: Codable, Sendable, Equatable {
    public let from: GatewayFrameSender
    public let fields: [String]
    public let optionalFields: [String]?
    public let optionalFieldValues: [String: Bool]?

    public init(
        from: GatewayFrameSender,
        fields: [String],
        optionalFields: [String]? = nil,
        optionalFieldValues: [String: Bool]? = nil
    ) {
        self.from = from
        self.fields = fields
        self.optionalFields = optionalFields
        self.optionalFieldValues = optionalFieldValues
    }
}

public struct GatewayBinaryFrameKindContract: Codable, Sendable, Equatable {
    public let from: GatewayFrameSender
    public let code: Int

    public init(from: GatewayFrameSender, code: Int) {
        self.from = from
        self.code = code
    }
}

public struct GatewayBinaryFramesContract: Codable, Sendable, Equatable {
    public let kindBytes: Int
    public let idBytes: Int
    public let kinds: [String: GatewayBinaryFrameKindContract]

    public init(kindBytes: Int, idBytes: Int, kinds: [String: GatewayBinaryFrameKindContract]) {
        self.kindBytes = kindBytes
        self.idBytes = idBytes
        self.kinds = kinds
    }
}

public struct GatewaySectionContract: Codable, Sendable, Equatable {
    public let frameField: String
    public let frames: [String: GatewayFrameContract]
    public let binaryFrames: GatewayBinaryFramesContract
    public let requestBodyMaxBytes: Int
    public let replyWindowBytes: Int
    public let bytesPerMegabyte: Int
    public let uploadLimitText: String
    public let usageLimits: [String]
    public let requestHeaders: [String]
    public let phoneRoutes: [HttpRoute]
}

public struct RelayControlSectionContract: Codable, Sendable, Equatable {
    public let phoneCalls: [HttpRoute]
    public let deletedCloseCode: Int
    public let phoneSocketHeaders: [String]
}

public struct RelayUpdatesSectionContract: Codable, Sendable, Equatable {
    public let phoneCalls: [HttpRoute]
    public let feedObject: String
    public let apkObject: String
    public let runtimeApkObject: String
    public let sandboxApkObject: String
    public let sandboxApkInput: String
    public let sandboxApkFields: [String]
    public let feedFields: [String]
    public let noFeedError: String
    public let maxBuild: Int
    public let maxApkBytes: Int
    public let maxNotes: Int
    public let maxNoteChars: Int
}

public struct RelayNarrowingSectionContract: Codable, Sendable, Equatable {
    public let kinds: [String]
    public let fields: [String]
    public let resultField: String
    public let results: [String]
}

public struct RelayDocument: Codable, Sendable, Equatable {
    public let gateway: GatewaySectionContract
    public let control: RelayControlSectionContract
    public let updates: RelayUpdatesSectionContract
    public let narrowing: RelayNarrowingSectionContract
}
