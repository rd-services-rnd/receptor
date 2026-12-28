import Foundation

public enum GatewayHttpReply: Equatable, Sendable {
    case json(status: Int, body: [String: JsonValue], headers: [String: String] = [:])
    case text(status: Int, contentType: String, body: String, headers: [String: String] = [:])
    case redirect(location: String)
    case empty(status: Int)
    case tooLarge
}

public struct GatewayReplyCutOff: Error, Equatable, Sendable {
    public init() {}
}

public enum GatewayReceivedBody: Equatable, Sendable {
    case text(String)
    case tooLarge
}

public enum GatewayHttpReplyConstants {
    public static let tooLargeText = "Too large"
    public static let eventStreamCacheControl = "no-cache"
    public static let notFoundText = "Not found"
    public static let failedText = "Receptor couldn't answer this request"
    public static let jsonContentType = "application/json"
    public static let textContentType = "text/plain"
    public static let contentLengthHeader = "content-length"
    public static let eventStreamContentType = "text/event-stream"

    public static func formatEventStreamMessage(_ json: [String: JsonValue]) throws -> String {
        let data = try JsonValue.object(json).toJsonData()
        let text = String(decoding: data, as: UTF8.self)
        return "event: message\ndata: \(text)\n\n"
    }
}

public func formatEventStreamMessage(_ json: [String: JsonValue]) throws -> String {
    try GatewayHttpReplyConstants.formatEventStreamMessage(json)
}
