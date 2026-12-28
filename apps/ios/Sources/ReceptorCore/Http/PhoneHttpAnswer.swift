import Foundation

public typealias EventStreamSend = @Sendable ([String: JsonValue]) async throws -> Void

public struct PhoneHttpEventStream: Sendable {
    public static let status = 200
    public static let headers = [
        PhoneHttpResponse.contentTypeHeader: GatewayHttpReplyConstants.eventStreamContentType,
        "cache-control": GatewayHttpReplyConstants.eventStreamCacheControl,
    ]

    private let write: @Sendable (@escaping EventStreamSend) async throws -> Void

    public init(write: @escaping @Sendable (@escaping EventStreamSend) async throws -> Void) {
        self.write = write
    }

    public func run(_ send: @escaping EventStreamSend) async throws {
        try await write(send)
    }

    public func collectWhole() async throws -> PhoneHttpResponse {
        let messages = EventStreamMessages()
        try await write { json in
            messages.append(try formatEventStreamMessage(json))
        }
        return PhoneHttpResponse(status: Self.status, headers: Self.headers, body: Data(messages.joined().utf8))
    }
}

public enum PhoneHttpAnswer: Sendable {
    case whole(PhoneHttpResponse)
    case eventStream(PhoneHttpEventStream)
}

private final class EventStreamMessages: @unchecked Sendable {
    private let lock = NSLock()
    private var messages: [String] = []

    func append(_ message: String) {
        lock.withLock {
            messages.append(message)
        }
    }

    func joined() -> String {
        lock.withLock {
            messages.joined()
        }
    }
}
