import Foundation
import ReceptorCore

struct LocalHttpMessage: Sendable, Equatable {
    let method: String
    let target: String
    let headers: [String: String]
    let body: Data

    var wantsClose: Bool {
        headers[LocalHttpParser.connectionHeader]?.lowercased() == LocalHttpParser.closeToken
    }
}

enum LocalHttpParse: Sendable, Equatable {
    case needMore
    case message(LocalHttpMessage, consumedBytes: Int)
    case reject(status: Int, text: String)
}

enum LocalHttpParser {
    static let maxHeadBytes = 16 * 1024
    static let maxBodyBytes = GatewayBodyLimit.mcp.maxBytes
    static let maxUnsignedBodyBytes: Int64 = 64 * 1024
    static let authorizationHeader = "authorization"
    static let connectionHeader = "connection"
    static let contentLengthHeader = "content-length"
    static let transferEncodingHeader = "transfer-encoding"
    static let closeToken = "close"
    static let badRequestStatus = 400
    static let lengthRequiredStatus = 411
    static let headTooLargeStatus = 431
    static let badRequestText = "Bad request"
    static let lengthRequiredText = "Send a Content-Length"
    static let headTooLargeText = "Headers too large"
    private static let headEnd = Data("\r\n\r\n".utf8)
    private static let httpVersionPrefix = "HTTP/1."

    static func parse(_ buffer: Data) -> LocalHttpParse {
        guard let endRange = buffer.firstRange(of: headEnd) else {
            return buffer.count > maxHeadBytes ? .reject(status: headTooLargeStatus, text: headTooLargeText) : .needMore
        }
        let headBytes = buffer.distance(from: buffer.startIndex, to: endRange.lowerBound)
        guard headBytes <= maxHeadBytes else {
            return .reject(status: headTooLargeStatus, text: headTooLargeText)
        }
        guard let head = String(data: buffer[buffer.startIndex..<endRange.lowerBound], encoding: .utf8),
              let parsed = parseHead(head) else {
            return .reject(status: badRequestStatus, text: badRequestText)
        }
        if parsed.headers[transferEncodingHeader] != nil {
            return .reject(status: lengthRequiredStatus, text: lengthRequiredText)
        }
        let rawLength = parsed.headers[contentLengthHeader] ?? "0"
        guard let length = Int64(rawLength), length >= 0 else {
            return .reject(status: badRequestStatus, text: badRequestText)
        }
        let limitBytes = parsed.headers[authorizationHeader] == nil ? maxUnsignedBodyBytes : maxBodyBytes
        guard length <= limitBytes else {
            return .reject(status: PhoneHttpResponse.tooLargeStatus, text: GatewayHttpReplyConstants.tooLargeText)
        }
        let bodyStart = endRange.upperBound
        let available = buffer.distance(from: bodyStart, to: buffer.endIndex)
        guard available >= Int(length) else {
            return .needMore
        }
        let bodyEnd = buffer.index(bodyStart, offsetBy: Int(length))
        let message = LocalHttpMessage(
            method: parsed.method,
            target: parsed.target,
            headers: parsed.headers,
            body: Data(buffer[bodyStart..<bodyEnd])
        )
        return .message(message, consumedBytes: buffer.distance(from: buffer.startIndex, to: bodyEnd))
    }

    private static func parseHead(_ head: String) -> (method: String, target: String, headers: [String: String])? {
        let lines = head.components(separatedBy: "\r\n")
        let requestLine = lines[0].split(separator: " ", omittingEmptySubsequences: false)
        guard requestLine.count == 3, requestLine[2].hasPrefix(httpVersionPrefix),
              !requestLine[0].isEmpty, !requestLine[1].isEmpty else {
            return nil
        }
        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":"), colon != line.startIndex else {
                return nil
            }
            let name = line[..<colon].lowercased()
            guard !name.contains(" ") else {
                return nil
            }
            let value = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
            if name == contentLengthHeader, let existing = headers[name], existing != value {
                return nil
            }
            headers[name] = value
        }
        return (String(requestLine[0]), String(requestLine[1]), headers)
    }
}
