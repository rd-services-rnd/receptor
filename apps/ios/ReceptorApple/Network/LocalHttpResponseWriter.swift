import Foundation
import ReceptorCore

enum LocalHttpResponseWriter {
    static let contentLengthHeader = "content-length"
    static let connectionHeader = "connection"
    static let keepAliveToken = "keep-alive"
    static let closeToken = "close"
    private static let reasons: [Int: String] = [
        200: "OK",
        201: "Created",
        204: "No Content",
        302: "Found",
        400: "Bad Request",
        401: "Unauthorized",
        403: "Forbidden",
        404: "Not Found",
        405: "Method Not Allowed",
        411: "Length Required",
        413: "Content Too Large",
        421: "Misdirected Request",
        429: "Too Many Requests",
        431: "Request Header Fields Too Large",
        500: "Internal Server Error",
        503: "Service Unavailable",
    ]
    private static let fallbackReason = "Status"

    static func build(_ response: PhoneHttpResponse, keepAlive: Bool) -> Data {
        var head = "HTTP/1.1 \(response.status) \(reasons[response.status] ?? fallbackReason)\r\n"
        for (name, value) in response.headers.sorted(by: { $0.key < $1.key })
        where name != contentLengthHeader && name != connectionHeader {
            head += "\(name): \(value)\r\n"
        }
        head += "\(contentLengthHeader): \(response.body.count)\r\n"
        head += "\(connectionHeader): \(keepAlive ? keepAliveToken : closeToken)\r\n\r\n"
        return Data(head.utf8) + response.body
    }
}
