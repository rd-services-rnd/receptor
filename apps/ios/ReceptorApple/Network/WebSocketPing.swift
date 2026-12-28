import Foundation

enum PingOutcome: Equatable, Sendable {
    case answered
    case unanswered
    case failed(code: Int)
    case ended
}

actor WebSocketPing {
    static let question = "ping"
    static let answer = "pong"
    static let answerTimeout = Duration.seconds(15)
    static let confirmationTimeout = Duration.seconds(2)

    private typealias Answer = @Sendable (PingOutcome) -> Void

    private var sent: UInt64 = 0
    private var received: UInt64 = 0
    private var heartbeat: UInt64?
    private var waiting: [UInt64: Answer] = [:]
    private var closed = false

    func send(
        on task: URLSessionWebSocketTask,
        timeout: Duration = answerTimeout,
        requiresPong: Bool = false
    ) async -> PingOutcome {
        guard !closed, !Task.isCancelled else { return .ended }
        sent += 1
        let number = sent
        let timer = Task {
            try await Task.sleep(for: timeout)
            finish(number, .unanswered)
        }
        defer { timer.cancel() }
        return await withTaskCancellationHandler {
            await FirstAnswer.wait { answer in
                waiting[number] = answer
                if !requiresPong { heartbeat = number }
                task.send(.string(Self.question)) { [weak self] error in
                    if let error {
                        let code = (error as NSError).code
                        Task { await self?.finish(number, .failed(code: code)) }
                    }
                }
            }
        } onCancel: {
            Task { await self.finish(number, .ended) }
        }
    }

    func receivedFrame(isPong: Bool) {
        if isPong, received < sent {
            received += 1
            finish(received, .answered)
        }
        if let heartbeat { finish(heartbeat, .answered) }
    }

    func close() {
        closed = true
        for number in waiting.keys { finish(number, .ended) }
    }

    private func finish(_ number: UInt64, _ outcome: PingOutcome) {
        if heartbeat == number { heartbeat = nil }
        waiting.removeValue(forKey: number)?(outcome)
    }
}
