import Foundation
import ReceptorCore

final class URLSessionGatewayWebSocketSession: GatewayWebSocketSession, @unchecked Sendable {
    let clockSkewMs: Int64?
    private var networkFailure = false
    private var isUnanswered = false
    var lostNetwork: Bool { lock.withLock { networkFailure || isUnanswered } }
    private let opening: WebSocketOpening?
    private let task: URLSessionWebSocketTask
    private let lock = NSLock()
    private let ping = WebSocketPing()
    private var pingTask: Task<Void, Never>?
    private var hasReportedClose = false

    init(
        task: URLSessionWebSocketTask,
        pingIntervalMs: Int64,
        pingTimeout: Duration = WebSocketPing.answerTimeout
    ) {
        self.task = task
        opening = task.delegate as? WebSocketOpening
        let header = (task.response as? HTTPURLResponse)?.value(forHTTPHeaderField: "Date")
        clockSkewMs = ConnectionEvent.clockSkewMs(dateHeader: header, nowMs: SystemClock().nowMs())
        pingTask = startPinging(intervalMs: pingIntervalMs, timeout: pingTimeout)
    }

    deinit {
        pingTask?.cancel()
    }

    func send(_ frame: GatewayFrame) async throws {
        do {
            try await task.send(Self.toMessage(frame))
        } catch {
            try Task.checkCancellation()
            throw GatewayWebSocketErrorMapping.toGatewayError(error, httpStatus: nil)
        }
    }

    func confirmFrames() async -> Bool {
        await ping.send(on: task, timeout: WebSocketPing.confirmationTimeout, requiresPong: true) == .answered
    }

    func receive() async throws -> GatewayWebSocketEvent? {
        if lock.withLock({ hasReportedClose }) {
            return nil
        }
        do {
            return try Self.toEvent(try await receiveMessage())
        } catch {
            await stopPinging()
            try Task.checkCancellation()
            if lock.withLock({ isUnanswered }) {
                throw GatewayWebSocketError.timeout
            }
            if let closed = findClosedEvent() {
                return closed
            }
            if let code = (error as? URLError)?.code, code == .networkConnectionLost || code == .notConnectedToInternet {
                lock.withLock { networkFailure = true }
            }
            AppLog.record(.webSocketReceiveFailed, code: (error as NSError).code)
            throw GatewayWebSocketErrorMapping.toGatewayError(error, httpStatus: nil)
        }
    }

    private func stopPinging() async {
        pingTask?.cancel()
        await ping.close()
    }

    func close(code: Int, reason: String) async {
        lock.withLock { hasReportedClose = true }
        await stopPinging()
        let closeCode = URLSessionWebSocketTask.CloseCode(rawValue: code) ?? .normalClosure
        task.cancel(with: closeCode, reason: Data(reason.utf8))
        await opening?.waitForCompletion()
    }

    private func receiveMessage() async throws -> URLSessionWebSocketTask.Message {
        while true {
            let message = try await withTaskCancellationHandler {
                try await task.receive()
            } onCancel: { [task] in
                task.cancel(with: .goingAway, reason: nil)
            }
            if case .string(WebSocketPing.answer) = message {
                await ping.receivedFrame(isPong: true)
                continue
            }
            await ping.receivedFrame(isPong: false)
            return message
        }
    }

    private func findClosedEvent() -> GatewayWebSocketEvent? {
        guard task.closeCode != .invalid else {
            return nil
        }
        lock.withLock { hasReportedClose = true }
        let reason = task.closeReason.flatMap { $0.isEmpty ? nil : String(decoding: $0, as: UTF8.self) }
        return .closed(code: task.closeCode.rawValue, reason: reason)
    }

    static func toMessage(_ frame: GatewayFrame) -> URLSessionWebSocketTask.Message {
        switch frame {
        case .text(let text): .string(text)
        case .binary(let data): .data(data)
        }
    }

    static func toEvent(_ message: URLSessionWebSocketTask.Message) throws -> GatewayWebSocketEvent {
        switch message {
        case .string(let text): .frame(.text(text))
        case .data(let data): .frame(.binary(data))
        @unknown default: throw GatewayTransportError.unknownMessage
        }
    }

    private func startPinging(intervalMs: Int64, timeout: Duration) -> Task<Void, Never>? {
        guard intervalMs > 0 else {
            return nil
        }
        return Task { [weak self, task, ping] in
            while !Task.isCancelled {
                do {
                    try await Task.sleep(for: .milliseconds(intervalMs))
                } catch {
                    AppLog.record(.webSocketSleepEnded)
                    return
                }
                switch await ping.send(on: task, timeout: timeout) {
                case .answered:
                    continue
                case .ended:
                    return
                case .failed(let code):
                    AppLog.record(.webSocketPingFailed, code: code)
                case .unanswered:
                    AppLog.record(.webSocketPingUnanswered)
                    self?.markUnanswered()
                }
                task.cancel(with: .goingAway, reason: nil)
                return
            }
        }
    }

    private func markUnanswered() {
        lock.withLock { isUnanswered = true }
    }
}
