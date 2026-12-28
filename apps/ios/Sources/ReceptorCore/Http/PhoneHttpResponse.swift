import Foundation

public struct PhoneHttpResponse: Sendable, Equatable {
    public static let contentTypeHeader = "content-type"
    public static let locationHeader = "location"
    public static let jsonContentType = "application/json"
    public static let plainTextContentType = "text/plain; charset=utf-8"
    public static let htmlContentType = "text/html; charset=utf-8"
    public static let redirectStatus = 302
    public static let tooLargeStatus = 413

    public let status: Int
    public let headers: [String: String]
    public let body: Data

    public init(status: Int, headers: [String: String] = [:], body: Data = Data()) {
        self.status = status
        self.headers = Self.buildLowercasedHeaders(headers)
        self.body = body
    }

    public func findHeader(_ name: String) -> String? {
        headers[name.lowercased()]
    }

    public func toBodyText() -> String {
        String(decoding: body, as: UTF8.self)
    }

    public func parseJsonBody() throws -> [String: JsonValue] {
        guard case .object(let object) = try JsonValue.parseData(body) else {
            throw JsonValueError.invalidJson
        }
        return object
    }

    public static func json(
        status: Int,
        body: [String: JsonValue],
        headers: [String: String] = [:]
    ) throws -> PhoneHttpResponse {
        var merged = headers
        merged[contentTypeHeader] = jsonContentType
        return PhoneHttpResponse(status: status, headers: merged, body: try JsonValue.object(body).toJsonData())
    }

    public static func text(
        status: Int,
        body: String,
        contentType: String = plainTextContentType,
        headers: [String: String] = [:]
    ) -> PhoneHttpResponse {
        var merged = headers
        merged[contentTypeHeader] = contentType
        return PhoneHttpResponse(status: status, headers: merged, body: Data(body.utf8))
    }

    public static func redirect(location: String) -> PhoneHttpResponse {
        PhoneHttpResponse(status: redirectStatus, headers: [locationHeader: location])
    }

    public static func empty(status: Int) -> PhoneHttpResponse {
        PhoneHttpResponse(status: status)
    }

    public static func buildTooLarge() -> PhoneHttpResponse {
        text(status: tooLargeStatus, body: GatewayHttpReplyConstants.tooLargeText)
    }

    private static func buildLowercasedHeaders(_ headers: [String: String]) -> [String: String] {
        var lowered: [String: String] = [:]
        for (name, value) in headers {
            lowered[name.lowercased()] = value
        }
        return lowered
    }
}
