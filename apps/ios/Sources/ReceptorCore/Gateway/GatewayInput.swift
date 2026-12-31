import Foundation
import ReceptorProtocol

public enum GatewayInput: Equatable, Sendable {
    public struct Request: Equatable, Sendable {
        public let id: String
        public let method: String
        public let path: String
        public let query: [String: String]
        public let headers: [String: String]
        public let body: GatewayBody
        public let call: DeviceSet.Call

        public init(
            id: String,
            method: String,
            path: String,
            query: [String: String],
            headers: [String: String],
            body: GatewayBody,
            call: DeviceSet.Call = .single
        ) {
            self.id = id
            self.method = method
            self.path = path
            self.query = query
            self.headers = headers
            self.body = body
            self.call = call
        }

        public func findHeader(_ name: String) -> String? {
            headers[name.lowercased()]
        }
    }

    public struct AwaitsBody: Equatable, Sendable {
        public let head: Request
        public let bodyBytes: Int

        public init(head: Request, bodyBytes: Int) {
            self.head = head
            self.bodyBytes = bodyBytes
        }

        public func complete(with body: Body) -> Request? {
            guard body.id == head.id, body.bytes.count == bodyBytes else {
                return nil
            }
            return Request(
                id: head.id,
                method: head.method,
                path: head.path,
                query: head.query,
                headers: head.headers,
                body: .binary(body.bytes),
                call: head.call
            )
        }
    }

    public struct Body: Equatable, Sendable {
        public let id: String
        public let bytes: Data

        public init(id: String, bytes: Data) {
            self.id = id
            self.bytes = bytes
        }
    }

    case ignored
    case invalid
    case request(Request)
    case awaitsBody(AwaitsBody)
    case body(Body)
    case cancel(id: String)
    case credit(id: String, bytes: Int64)
    case usageLimit(GatewayUsageLimit)
    case route(GatewayRoute, reportsReady: Bool)
    case owner(GatewayOwner)
    case connectionReady(ConnectionRef)

    public static let maxFrameBytes = 8 * 1024 * 1024
    public static let maxBodyBytes = Int64(maxFrameBytes - GatewayBinaryFrame.headerBytes)
    public static let forwardedHeaders = Set(GatewayConstants.requestHeaders)
    public static let bodyBytesField = GatewayConstants.requestBodyBytesField
    public static let linkedField = GatewayConstants.ownerLinkedField

    private static let methods: Set<String> = ["GET", "POST", "PUT"]
    private static let tooLargeMessage = "Gateway frame too large"
    private static let invalidMessage = "Invalid gateway frame"

    public static func parse(text: String, recordFailure: FailureRecorder) -> GatewayInput {
        if GatewayBody.countUtf8Bytes(text) > Int64(maxFrameBytes) {
            recordFailure(tooLargeMessage)
            return .invalid
        }
        guard let fields = parseObject(text) else {
            recordFailure(invalidMessage)
            return .invalid
        }
        let parsed = parseFrame(fields)
        if parsed == .invalid {
            recordFailure(invalidMessage)
        }
        return parsed
    }

    public static func parseBinary(_ bytes: Data, recordFailure: FailureRecorder) -> GatewayInput {
        if bytes.count > maxFrameBytes {
            recordFailure(tooLargeMessage)
            return .invalid
        }
        guard let frame = GatewayBinaryFrame.find(bytes), frame.kind == .requestBody else {
            recordFailure(invalidMessage)
            return .invalid
        }
        return .body(Body(id: frame.id, bytes: frame.payload))
    }

    private static func parseFrame(_ fields: [String: JsonValue]) -> GatewayInput {
        guard let typeName = fields[GatewayConstants.frameField]?.stringValue,
              let frameType = GatewayFrameType.find(wireName: typeName) else {
            return .ignored
        }
        switch frameType {
        case .request:
            return parseRequest(fields)
        case .cancel:
            guard let id = findId(in: fields) else {
                return .invalid
            }
            return .cancel(id: id)
        case .credit:
            return parseCredit(fields)
        case .limit:
            guard let limit = GatewayUsageLimit.find(fields: fields) else {
                return .invalid
            }
            return .usageLimit(limit)
        case .route:
            guard let prefix = fields["prefix"]?.stringValue,
                  let route = GatewayRoute.find(prefix) else {
                return .invalid
            }
            return .route(route, reportsReady: fields[GatewayConstants.routeReadyField]?.boolValue == true)
        case .owner:
            guard let isLinked = fields[linkedField]?.boolValue else {
                return .invalid
            }
            guard isLinked else { return .owner(.unlinked) }
            guard let field = fields[GatewaySignIn.accountKey] else { return .owner(.linked(nil)) }
            guard let account = GatewayAccount.find(field.stringValue) else { return .owner(.invalidLabel) }
            return .owner(.linked(account))
        case .connectionReady:
            guard let ref = try? ConnectionRef.parse(fields["ref"]?.stringValue) else {
                return .invalid
            }
            return .connectionReady(ref)
        case .head, .chunk, .end, .connectionEnded:
            return .ignored
        }
    }

    private static func parseRequest(_ fields: [String: JsonValue]) -> GatewayInput {
        guard let id = findId(in: fields),
              let method = fields["method"]?.stringValue,
              methods.contains(method),
              let target = fields["path"]?.stringValue,
              target.hasPrefix("/"),
              !target.contains("#"),
              let text = fields["body"]?.stringValue,
              let rawHeaders = fields["headers"]?.objectValue else {
            return .invalid
        }
        let queryStart = target.firstIndex(of: "?")
        let path = queryStart.map { String(target[..<$0]) } ?? target
        let rawQuery = queryStart.map { String(target[target.index(after: $0)...]) } ?? ""
        guard let query = parseQuery(rawQuery) else {
            return .invalid
        }
        var forwarded: [String: String] = [:]
        for (name, value) in rawHeaders {
            guard let headerText = value.stringValue else {
                return .invalid
            }
            let lower = name.lowercased()
            if DeviceSet.headers.contains(lower) && forwarded[lower] != nil {
                return .invalid
            }
            if forwardedHeaders.contains(lower) || DeviceSet.headers.contains(lower) {
                forwarded[lower] = headerText
            }
        }
        guard let call = try? DeviceSet.Call.parse(headers: forwarded) else {
            return .invalid
        }
        guard let bodyBytesValue = fields[bodyBytesField] else {
            return .request(Request(id: id, method: method, path: path, query: query, headers: forwarded, body: .text(text), call: call))
        }
        guard text.isEmpty,
              let count = bodyBytesValue.int64Value,
              count >= 1,
              count <= maxBodyBytes else {
            return .invalid
        }
        let head = Request(id: id, method: method, path: path, query: query, headers: forwarded, body: .text(""), call: call)
        return .awaitsBody(AwaitsBody(head: head, bodyBytes: Int(count)))
    }

    private static func parseCredit(_ fields: [String: JsonValue]) -> GatewayInput {
        guard let id = findId(in: fields),
              let bytes = fields["bytes"]?.int64Value,
              bytes >= 1,
              bytes <= GatewayReply.replyWindowBytes else {
            return .invalid
        }
        return .credit(id: id, bytes: bytes)
    }

    static func parseQuery(_ text: String) -> [String: String]? {
        var query: [String: String] = [:]
        for pair in text.split(separator: "&", omittingEmptySubsequences: true) {
            let rawName: String
            let rawValue: String
            if let eq = pair.firstIndex(of: "=") {
                rawName = String(pair[..<eq])
                rawValue = String(pair[pair.index(after: eq)...])
            } else {
                rawName = String(pair)
                rawValue = ""
            }
            guard let name = decodePercent(rawName, plusAsSpace: true),
                  let value = decodePercent(rawValue, plusAsSpace: true) else {
                return nil
            }
            if query[name] == nil {
                query[name] = value
            }
        }
        return query
    }

    static func decodePercent(_ text: String, plusAsSpace: Bool) -> String? {
        let bytes = Array(text.utf8)
        var out: [UInt8] = []
        out.reserveCapacity(bytes.count)
        var index = 0
        while index < bytes.count {
            let byte = bytes[index]
            if plusAsSpace && byte == 0x2b {
                out.append(0x20)
                index += 1
            } else if byte == 0x25 {
                guard index + 2 < bytes.count,
                      let high = hexNibble(bytes[index + 1]),
                      let low = hexNibble(bytes[index + 2]) else {
                    return nil
                }
                out.append((high << 4) | low)
                index += 3
            } else {
                out.append(byte)
                index += 1
            }
        }
        return String(bytes: out, encoding: .utf8)
    }

    private static func hexNibble(_ byte: UInt8) -> UInt8? {
        switch byte {
        case 0x30...0x39: byte - 0x30
        case 0x41...0x46: byte - 0x41 + 10
        case 0x61...0x66: byte - 0x61 + 10
        default: nil
        }
    }

    private static func parseObject(_ text: String) -> [String: JsonValue]? {
        guard let value = try? JsonValue.parseData(Data(text.utf8)) else {
            return nil
        }
        return value.objectValue
    }

    private static func findId(in fields: [String: JsonValue]) -> String? {
        guard let id = fields["id"]?.stringValue, GatewayRequestId.isWellFormed(id) else {
            return nil
        }
        return id
    }
}

