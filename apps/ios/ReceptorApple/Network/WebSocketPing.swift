import Foundation
import Synchronization

enum PingOutcome: Equatable {
    case answered
    case unanswered
    case failed(code: Int)
    case ended
}

final class WebSocketPing: Sendable {
    static let question = "ping"
    static let answer = "pong"
    static let answerTimeout = Duration.seconds(15)

    private typealias Answer = @Sendable (PingOutcome) -> Void

    private let waiting = Mutex<Answer?>(nil)

    func send(on task: URLSessionWebSocketTask, timeout: Duration = answerTimeout) async -> PingOutcome {
        let timer = Task {
            try await Task.sleep(for: timeout)
            finish(.unanswered)
        }
        defer { timer.cancel() }
        return await FirstAnswer.wait { answer in
            waiting.withLock { $0 = answer }
            task.send(.string(Self.question)) { [self] error in
                if let error {
                    finish(.failed(code: (error as NSError).code))
                }
            }
        }
    }

    func finish(_ outcome: PingOutcome) {
        let answer = waiting.withLock { waiting in
            defer { waiting = nil }
            return waiting
        }
        answer?(outcome)
    }
}
