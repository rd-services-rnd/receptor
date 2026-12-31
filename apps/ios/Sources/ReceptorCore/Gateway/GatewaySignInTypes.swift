#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation
import ReceptorProtocol

public enum GatewaySignInError: Error, Equatable, Sendable {
    case invalidVerifier
}

public enum GatewaySignIn: Equatable, Sendable {
    public struct Started: Equatable, Sendable {
        public let verifier: String
        public let startedAtMs: Int64

        public init(verifier: String, startedAtMs: Int64) {
            self.verifier = verifier
            self.startedAtMs = startedAtMs
        }

        public func isCurrent(at nowMs: Int64) -> Bool {
            isWithin(signInWindowMs, since: startedAtMs, nowMs: nowMs)
        }
    }

    public struct Confirming: Equatable, Sendable {
        public let grant: GatewayGrant
        public let verifier: String
        public let account: GatewayAccount
        public let receivedAtMs: Int64

        public init(grant: GatewayGrant, verifier: String, account: GatewayAccount, receivedAtMs: Int64) {
            self.grant = grant
            self.verifier = verifier
            self.account = account
            self.receivedAtMs = receivedAtMs
        }

        public func isCurrent(at nowMs: Int64) -> Bool {
            isWithin(confirmWindowMs, since: receivedAtMs, nowMs: nowMs)
        }

        public func toGranted() -> Granted {
            Granted(grant: grant, verifier: verifier)
        }
    }

    public struct Granted: Equatable, Sendable {
        public let grant: GatewayGrant
        public let verifier: String

        public init(grant: GatewayGrant, verifier: String) {
            self.grant = grant
            self.verifier = verifier
        }
    }

    case none
    case started(Started)
    case confirming(Confirming)
    case granted(Granted)

    public static let enrolPagePath = "/enrol"
    public static let appScheme = "app.receptor.broker"
    public static let appHost = "enrol"
    public static let verifierBytes = 32
    public static let verifierLength = 43
    public static let signInWindowMs: Int64 = 30 * 60_000
    public static let confirmWindowMs: Int64 = 10 * 60_000
    public static let declinedOutcome = "declined"
    public static let unreadableLinkLogEvent = "Gateway sign-in link refused: the link could not be read"

    private static let challengeKey = "challenge"
    private static let grantKey = "grant"
    private static let enrolGrantKey = "enrolGrant"
    private static let pendingGrantKey = "pendingGrant"
    static let accountKey = "account"
    private static let signatureKey = "signature"
    private static let verifierKey = "verifier"
    private static let startedAtMsKey = "startedAtMs"
    private static let receivedAtMsKey = "receivedAtMs"

    public func toStored() -> String {
        let fields: [String: JsonValue]
        switch self {
        case .none:
            return ""
        case .started(let value):
            fields = [
                Self.verifierKey: .string(value.verifier),
                Self.startedAtMsKey: .int(value.startedAtMs),
            ]
        case .confirming(let value):
            fields = [
                Self.pendingGrantKey: .string(value.grant.value),
                Self.verifierKey: .string(value.verifier),
                Self.accountKey: .string(value.account.value),
                Self.receivedAtMsKey: .int(value.receivedAtMs),
            ]
        case .granted(let value):
            fields = [
                Self.grantKey: .string(value.grant.value),
                Self.verifierKey: .string(value.verifier),
            ]
        }
        let data = (try? JsonValue.object(fields).toJsonData()) ?? Data()
        return String(decoding: data, as: UTF8.self)
    }

    public static func start(verifier: String, nowMs: Int64) throws -> Started {
        guard isValidVerifier(verifier) else {
            throw GatewaySignInError.invalidVerifier
        }
        return Started(verifier: verifier, startedAtMs: nowMs)
    }

    public static func buildChallenge(verifier: String) -> String {
        let digest = SHA256.hash(data: Data(verifier.utf8))
        return P256Primitives.encodeBase64Url(Data(digest))
    }

    public static func buildSignInUrl(gatewayBase: String, started: Started) -> String {
        var base = gatewayBase
        while base.hasSuffix("/") {
            base.removeLast()
        }
        return "\(base)\(enrolPagePath)?\(challengeKey)=\(buildChallenge(verifier: started.verifier))&\(PhoneAgentsConstants.joinsAgentsField)=true"
    }

    public static func isAppAddress(_ address: String?) -> Bool {
        address?.hasPrefix("\(appScheme)://\(appHost)") == true
    }

    public static func parseAppAddress(_ address: String?) -> GatewayEnrolLink? {
        guard let address,
              isAppAddress(address),
              let components = URLComponents(string: address),
              components.scheme == appScheme,
              components.host == appHost,
              components.path.isEmpty || components.path == "/" else {
            return nil
        }
        let parts = (components.percentEncodedQuery ?? "").split(separator: "&", omittingEmptySubsequences: false).map(String.init)
        guard let grant = GatewayGrant.find(findSingleQueryValue(enrolGrantKey, in: parts)),
              let account = GatewayAccount.find(findSingleQueryValue(accountKey, in: parts)),
              let signature = P256Primitives.findRawSignature(findSingleQueryValue(signatureKey, in: parts)) else {
            return nil
        }
        return GatewayEnrolLink(grant: grant, account: account, signature: signature)
    }

    public static func parseStored(_ text: String?, recordFailure: FailureRecorder) -> GatewaySignIn {
        guard let text, !text.isEmpty else {
            return .none
        }
        let parsed = (try? JsonValue.parseData(Data(text.utf8)).objectValue).flatMap(parseFields)
        if parsed == nil {
            recordFailure("Gateway sign-in state unreadable")
        }
        return parsed ?? .none
    }

    private static func parseFields(_ fields: [String: JsonValue]) -> GatewaySignIn? {
        guard let verifier = fields[verifierKey]?.stringValue, isValidVerifier(verifier) else {
            return nil
        }
        if fields[pendingGrantKey] != nil {
            return parseConfirming(fields, verifier: verifier).map(GatewaySignIn.confirming)
        }
        if fields[grantKey] != nil {
            return GatewayGrant.find(fields[grantKey]?.stringValue).map {
                .granted(Granted(grant: $0, verifier: verifier))
            }
        }
        return fields[startedAtMsKey]?.int64Value.map {
            .started(Started(verifier: verifier, startedAtMs: $0))
        }
    }

    private static func parseConfirming(_ fields: [String: JsonValue], verifier: String) -> Confirming? {
        guard let grant = GatewayGrant.find(fields[pendingGrantKey]?.stringValue),
              let account = GatewayAccount.find(fields[accountKey]?.stringValue),
              let receivedAtMs = (fields[receivedAtMsKey] ?? fields[startedAtMsKey])?.int64Value else {
            return nil
        }
        return Confirming(grant: grant, verifier: verifier, account: account, receivedAtMs: receivedAtMs)
    }

    private static func findSingleQueryValue(_ name: String, in parts: [String]) -> String? {
        let prefix = "\(name)="
        let matches = parts.filter { $0.hasPrefix(prefix) }
        guard matches.count == 1, let match = matches.first else {
            return nil
        }
        let raw = String(match.dropFirst(prefix.count))
        return GatewayInput.decodePercent(raw, plusAsSpace: true)
    }

    private static func isValidVerifier(_ text: String) -> Bool {
        let bytes = Array(text.utf8)
        return bytes.count == verifierLength && bytes.allSatisfy(GatewayGrant.isBase64UrlByte)
    }

    private static func isWithin(_ windowMs: Int64, since startMs: Int64, nowMs: Int64) -> Bool {
        let elapsed = nowMs - startMs
        return elapsed >= 0 && elapsed < windowMs
    }
}
