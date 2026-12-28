import Foundation

enum GatewayTransportError: Error, Equatable, Sendable {
    case invalidUrl
    case notHttpResponse
    case unknownMessage
}

enum GatewayUrl {
    static func parse(_ text: String) throws -> URL {
        guard let url = URL(string: text), url.scheme != nil, url.host() != nil else {
            throw GatewayTransportError.invalidUrl
        }
        return url
    }
}
