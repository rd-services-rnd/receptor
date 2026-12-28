import Foundation

public enum PhoneHttpRequestError: Error, Sendable, Equatable {
    case invalidTarget
    case invalidQuery
}

public struct PhoneHttpRequest: Sendable, Equatable {
    public let method: String
    public let path: String
    public let query: [String: String]
    public let body: Data
    public let source: SignInSource
    private let headers: [String: String]

    public init(
        method: String,
        path: String,
        query: [String: String] = [:],
        headers: [String: String] = [:],
        body: Data = Data(),
        source: SignInSource = .unreported
    ) {
        self.method = method.uppercased()
        self.path = path
        self.query = query
        self.headers = Self.buildLowercasedHeaders(headers)
        self.body = body
        self.source = source
    }

    public var bodySizeBytes: Int64 {
        Int64(body.count)
    }

    public func findHeader(_ name: String) -> String? {
        headers[name.lowercased()]
    }

    public func toBodyText() -> String {
        String(decoding: body, as: UTF8.self)
    }

    public static func parse(
        method: String,
        target: String,
        headers: [String: String],
        body: Data,
        source: SignInSource
    ) throws -> PhoneHttpRequest {
        guard target.hasPrefix("/"), !target.contains("#") else {
            throw PhoneHttpRequestError.invalidTarget
        }
        let queryStart = target.firstIndex(of: "?")
        let path = queryStart.map { String(target[..<$0]) } ?? target
        let rawQuery = queryStart.map { String(target[target.index(after: $0)...]) } ?? ""
        guard let query = GatewayInput.parseQuery(rawQuery) else {
            throw PhoneHttpRequestError.invalidQuery
        }
        return PhoneHttpRequest(
            method: method,
            path: path,
            query: query,
            headers: headers,
            body: body,
            source: source
        )
    }

    public static func build(gateway request: GatewayInput.Request) -> PhoneHttpRequest {
        PhoneHttpRequest(
            method: request.method,
            path: request.path,
            query: request.query,
            headers: request.headers,
            body: request.body.toData(),
            source: .gateway
        )
    }

    private static func buildLowercasedHeaders(_ headers: [String: String]) -> [String: String] {
        var lowered: [String: String] = [:]
        for (name, value) in headers {
            lowered[name.lowercased()] = value
        }
        return lowered
    }
}
