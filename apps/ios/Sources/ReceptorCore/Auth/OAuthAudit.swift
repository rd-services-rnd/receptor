import Foundation

public enum OAuthAuditAction: String, CaseIterable, Sendable, Equatable, Hashable {
    case signInHandedBack = "signin.handed_back"
    case signInReplaced = "signin.replaced"
    case signInToken = "signin.token"
    case tokenRefused = "token.refused"

    public var key: String {
        rawValue
    }
}

public final class OAuthAuditRateLimit: @unchecked Sendable {
    private let maxPerWindow: Int
    private let windowMs: Int64
    private let clock: any Clock
    private let lock = NSLock()
    private var admittedMs: [Int64] = []

    public init(maxPerWindow: Int, windowMs: Int64, clock: any Clock) {
        self.maxPerWindow = maxPerWindow
        self.windowMs = windowMs
        self.clock = clock
    }

    public func admit() -> Bool {
        lock.withLock {
            let nowMs = clock.nowMs()
            while let first = admittedMs.first, nowMs - first >= windowMs {
                admittedMs.removeFirst()
            }
            guard admittedMs.count < maxPerWindow else {
                return false
            }
            admittedMs.append(nowMs)
            return true
        }
    }
}

final class OAuthRefusalLimits: @unchecked Sendable {
    private static let windowMs: Int64 = 60_000

    private let clock: any Clock
    private let lock = NSLock()
    private let unknownCallers: OAuthAuditRateLimit
    private var byKnownCaller: [String: OAuthAuditRateLimit] = [:]

    init(clock: any Clock) {
        self.clock = clock
        self.unknownCallers = Self.buildLimit(clock: clock)
    }

    func admit(knownCaller id: String?) -> Bool {
        guard let id else {
            return unknownCallers.admit()
        }
        return lock.withLock {
            let limit = byKnownCaller[id] ?? Self.buildLimit(clock: clock)
            byKnownCaller[id] = limit
            return limit.admit()
        }
    }

    private static func buildLimit(clock: any Clock) -> OAuthAuditRateLimit {
        OAuthAuditRateLimit(maxPerWindow: AuthServer.tokenRefusalsRecordedPerMinute, windowMs: windowMs, clock: clock)
    }
}

public enum OAuthSignInRefusal {
    public static let outcome = "failed"
    static let unknownClient = "unknown client"
    static let unknownGrant = "?"
    private static let reasonsEndingASignIn: Set<String> = [TokenErrors.refreshReused, TokenErrors.pkceFailed]
    private static let refusedSeparator = " refused: "
    private static let grantSeparator = ": "

    public static func build(client: String, grant: String, reason: String) -> String {
        "\(client)\(grantSeparator)\(grant)\(refusedSeparator)\(reason)"
    }

    static func endsASignIn(reason: String) -> Bool {
        reasonsEndingASignIn.contains(reason)
    }
}

public enum OAuthTokenRefusal: Sendable, Equatable {
    case unknownToken
    case otherAddress(String)

    public var outcome: String {
        switch self {
        case .unknownToken: "unknown_token"
        case .otherAddress: "other_address"
        }
    }

    public var detail: String {
        switch self {
        case .unknownToken: ""
        case .otherAddress(let client): client
        }
    }
}
