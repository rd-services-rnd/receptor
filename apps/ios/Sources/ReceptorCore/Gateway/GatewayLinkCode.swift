import Foundation

public enum GatewayLinkCode: Equatable, Sendable {
    public struct Issued: Equatable, Hashable, Sendable {
        public let code: String
        public let expiresInSeconds: Int64

        public init(code: String, expiresInSeconds: Int64) {
            self.code = code
            self.expiresInSeconds = expiresInSeconds
        }

        public func toExpiresAtMs(answeredAtMs: Int64) -> Int64 {
            answeredAtMs + expiresInSeconds * msPerSecond
        }

        public func isBeforeExpiry(answeredAtMs: Int64, nowMs: Int64) -> Bool {
            nowMs < toExpiresAtMs(answeredAtMs: answeredAtMs)
        }
    }

    case issued(Issued)
    case gatewayOff
    case refused
    case failed

    public static let path = "/v1/phone/link-code"
    public static let linkPagePath = "/link"

    private static let issuedWire = "issued"
    private static let offWire = "off"
    private static let refusedWire = "refused"
    private static let failedWire = "failed"
    private static let resultKey = "result"
    private static let codeKey = "code"
    private static let expiresInSecondsKey = "expiresInSeconds"
    private static let msPerSecond: Int64 = 1_000
    private static let maxLifetimeSeconds: Int64 = 24 * 60 * 60
    private static let httpOk = 200
    private static let httpUnauthorized = 401
    private static let httpNotFound = 404
    private static let codeByteLength = 14
    private static let dashByte: UInt8 = 0x2d
    private static let crockfordAlphabet: Set<UInt8> = Set("0123456789ABCDEFGHJKMNPQRSTVWXYZ".utf8)

    public var wireResult: String {
        switch self {
        case .issued: Self.issuedWire
        case .gatewayOff: Self.offWire
        case .refused: Self.refusedWire
        case .failed: Self.failedWire
        }
    }

    public func toWire() -> [String: JsonValue] {
        var fields: [String: JsonValue] = [Self.resultKey: .string(wireResult)]
        if case .issued(let issued) = self {
            fields[Self.codeKey] = .string(issued.code)
            fields[Self.expiresInSecondsKey] = .int(issued.expiresInSeconds)
        }
        return fields
    }

    public static func parseReply(status: Int, body: String) -> GatewayLinkCode {
        switch status {
        case httpOk:
            parseIssuedReply(body).map(GatewayLinkCode.issued) ?? .failed
        case httpUnauthorized:
            .refused
        case httpNotFound:
            .gatewayOff
        default:
            .failed
        }
    }

    public static func parseWire(_ fields: [String: JsonValue]) -> GatewayLinkCode {
        switch fields[resultKey]?.stringValue {
        case issuedWire:
            parseIssued(fields).map(GatewayLinkCode.issued) ?? .failed
        case offWire:
            .gatewayOff
        case refusedWire:
            .refused
        default:
            .failed
        }
    }

    private static func parseIssuedReply(_ body: String) -> Issued? {
        guard let fields = try? JsonValue.parseData(Data(body.utf8)).objectValue else {
            return nil
        }
        return parseIssued(fields)
    }

    private static func parseIssued(_ fields: [String: JsonValue]) -> Issued? {
        buildIssued(
            code: fields[codeKey]?.stringValue,
            expiresInSeconds: fields[expiresInSecondsKey]?.int64Value
        )
    }

    private static func buildIssued(code: String?, expiresInSeconds: Int64?) -> Issued? {
        guard let code, isValidCodeShape(code),
              let expiresInSeconds,
              expiresInSeconds >= 1,
              expiresInSeconds <= maxLifetimeSeconds else {
            return nil
        }
        return Issued(code: code, expiresInSeconds: expiresInSeconds)
    }

    private static func isValidCodeShape(_ code: String) -> Bool {
        let bytes = Array(code.utf8)
        guard bytes.count == codeByteLength else {
            return false
        }
        for (index, byte) in bytes.enumerated() {
            if index == 4 || index == 9 {
                if byte != dashByte {
                    return false
                }
            } else if !crockfordAlphabet.contains(byte) {
                return false
            }
        }
        return true
    }
}
