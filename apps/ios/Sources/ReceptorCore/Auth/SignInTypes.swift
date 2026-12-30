import Foundation

public struct SignInSource: Sendable, Equatable, Hashable {
    private static let peerPrefix = "peer:"
    private static let maxAddressLength = 64

    public static let gateway = SignInSource(value: "gateway")
    static let ownPhone = SignInSource(value: "own-phone")
    public static let unreported = SignInSource(value: "unreported")

    public let value: String

    private init(value: String) {
        self.value = value
    }

    public func findPeer() -> String? {
        guard value.hasPrefix(Self.peerPrefix) else {
            return nil
        }
        return String(value.dropFirst(Self.peerPrefix.count))
    }

    public static func ofPeer(_ address: String) -> SignInSource {
        SignInSource(value: peerPrefix + String(address.prefix(maxAddressLength)))
    }

    public static func parse(_ raw: String?) -> SignInSource {
        guard let raw else {
            return unreported
        }
        if raw == gateway.value {
            return gateway
        }
        let minLength = peerPrefix.count + 1
        let maxLength = peerPrefix.count + maxAddressLength
        if raw.hasPrefix(peerPrefix), (minLength...maxLength).contains(raw.count) {
            return SignInSource(value: raw)
        }
        return unreported
    }
}

public enum SignInPath: Codable, Sendable, Equatable, Hashable {
    case thisPhone
    case receptorAddress
    case tailnet(peer: String)
    case unknown

    private enum CodingKeys: String, CodingKey {
        case type
        case peer
    }

    private enum WireType {
        static let thisPhone = "receptor.core.auth.SignInPath.ThisPhone"
        static let receptorAddress = "receptor.core.auth.SignInPath.ReceptorAddress"
        static let tailnet = "receptor.core.auth.SignInPath.Tailnet"
        static let unknown = "receptor.core.auth.SignInPath.Unknown"
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let typeName = try container.decode(String.self, forKey: .type)
        switch typeName {
        case WireType.thisPhone:
            self = .thisPhone
        case WireType.receptorAddress:
            self = .receptorAddress
        case WireType.tailnet:
            let peer = try container.decode(String.self, forKey: .peer)
            self = .tailnet(peer: peer)
        case WireType.unknown:
            self = .unknown
        default:
            throw DecodingError.dataCorruptedError(
                forKey: .type,
                in: container,
                debugDescription: "Unknown SignInPath type: \(typeName)"
            )
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .thisPhone:
            try container.encode(WireType.thisPhone, forKey: .type)
        case .receptorAddress:
            try container.encode(WireType.receptorAddress, forKey: .type)
        case .tailnet(let peer):
            try container.encode(WireType.tailnet, forKey: .type)
            try container.encode(peer, forKey: .peer)
        case .unknown:
            try container.encode(WireType.unknown, forKey: .type)
        }
    }

    public static func build(source: SignInSource) -> SignInPath {
        if source == .gateway || source == .ownPhone {
            return .receptorAddress
        }
        guard let peer = source.findPeer() else {
            return .unknown
        }
        if isLoopbackHost(peer) {
            return .thisPhone
        }
        if isTailnetAddress(peer) {
            return .tailnet(peer: peer)
        }
        return .unknown
    }
}

public enum SignInTarget: Sendable, Equatable, Hashable {
    case newAgent
    case replace(connectionId: String)

    public static func forApproval(reconnecting: Connection?, clientName: String) -> Self {
        guard let reconnecting, ReplaceableAgents.isSameApp(clientName, reconnecting.clientName) else {
            return .newAgent
        }
        return .replace(connectionId: reconnecting.id)
    }
}

public enum SignInAnswer: Sendable, Equatable, Hashable {
    case approved
    case wrongNumber
    case noValidFingerprint
    case declined

    public static func decide(
        approved: Bool,
        signed: Bool,
        match: MatchNumber,
        pickedNumber: String?
    ) -> SignInAnswer {
        if let pickedNumber, !match.isAnswer(pickedNumber) {
            return .wrongNumber
        }
        if !approved {
            return .declined
        }
        guard pickedNumber != nil else {
            return .wrongNumber
        }
        if !signed {
            return .noValidFingerprint
        }
        return .approved
    }
}

public enum SignInOutcome: String, CaseIterable, Sendable, Equatable, Hashable {
    case approved = "approved"
    case numberMismatch = "declined (number did not match)"
    case noValidFingerprint = "declined (no valid fingerprint)"
    case noAnswer = "no answer"
    case declined = "declined"

    public var text: String {
        rawValue
    }

    public static func find(_ text: String) -> SignInOutcome? {
        SignInOutcome(rawValue: text)
    }
}

public enum SignInTitle {
    public static func build(clientName: String, deviceNoun: String) -> String {
        "Connect \(clientName) to this \(deviceNoun)?"
    }
}

struct SignInDecision: Sendable, Equatable {
    let reply: AuthorizeReply
    let expiresAtMs: Int64

    func isExpired(nowMs: Int64) -> Bool {
        expiresAtMs < nowMs
    }

    static func build(reply: AuthorizeReply, nowMs: Int64) -> SignInDecision {
        SignInDecision(reply: reply, expiresAtMs: nowMs + AuthServer.codeTtlMs)
    }
}

enum SignInConnection {
    static func buildNew(
        id: String,
        grant: String,
        pending: PendingAuthorization,
        name: String?,
        via: String,
        nowMs: Int64
    ) -> Connection {
        Connection(
            id: id,
            clientId: pending.clientId,
            clientName: pending.clientName,
            redirectUri: pending.redirectUri,
            grant: grant,
            createdAt: nowMs,
            lastUsedAt: nowMs,
            name: name ?? pending.clientName,
            via: via,
            path: pending.path
        )
    }

    static func buildReplacement(
        kept: Connection,
        grant: String,
        pending: PendingAuthorization,
        via: String
    ) -> Connection {
        kept.with(
            clientId: pending.clientId,
            clientName: pending.clientName,
            redirectUri: pending.redirectUri,
            grant: grant,
            signedInAt: .some(nil),
            via: via,
            path: pending.path
        )
    }
}
