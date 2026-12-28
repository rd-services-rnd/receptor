import Foundation
import ReceptorCore

struct URLSessionGatewayWebSocket: GatewayWebSocketPort {
    private let session: URLSession

    init(session: URLSession = .shared) {
        self.session = session
    }

    func connect(
        url: String,
        headers: [(String, String)],
        pingIntervalMs: Int64
    ) async throws -> any GatewayWebSocketSession {
        var request = URLRequest(url: try GatewayUrl.parse(url))
        for (name, value) in headers {
            request.addValue(value, forHTTPHeaderField: name)
        }
        let task = session.webSocketTask(with: request)
        task.maximumMessageSize = GatewayInput.maxFrameBytes
        do {
            try await WebSocketOpening.open(task)
        } catch {
            task.cancel(with: .goingAway, reason: nil)
            try Task.checkCancellation()
            AppLog.record(.webSocketConnectFailed, code: (error as NSError).code)
            throw GatewayWebSocketErrorMapping.toGatewayError(error, httpStatus: Self.findHttpStatus(task))
        }
        return URLSessionGatewayWebSocketSession(task: task, pingIntervalMs: pingIntervalMs)
    }

    static func findHttpStatus(_ task: URLSessionTask) -> Int? {
        (task.response as? HTTPURLResponse)?.statusCode
    }
}
