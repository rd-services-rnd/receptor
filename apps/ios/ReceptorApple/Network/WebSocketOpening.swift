import Foundation

final class WebSocketOpening: NSObject, URLSessionWebSocketDelegate, @unchecked Sendable {
    private let completion = DispatchGroup()
    private var completed = false
    private let lock = NSLock()
    private var waiter: CheckedContinuation<Void, any Error>?
    private var outcome: Result<Void, any Error>?

    override init() {
        super.init()
        completion.enter()
    }

    func waitForCompletion() async {
        await withCheckedContinuation { continuation in
            DispatchQueue.global(qos: .utility).async { [completion] in
                _ = completion.wait(timeout: .now() + .milliseconds(500))
                continuation.resume()
            }
        }
    }

    func waitDuringExpiry() {
        _ = completion.wait(timeout: .now() + .milliseconds(50))
    }

    private func complete() {
        lock.withLock {
            guard !completed else { return }
            completed = true
            completion.leave()
        }
    }

    static func open(_ task: URLSessionWebSocketTask) async throws {
        let opening = WebSocketOpening()
        task.delegate = opening
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                opening.wait(continuation)
                task.resume()
            }
        } onCancel: {
            task.cancel(with: .goingAway, reason: nil)
            opening.finish(.failure(CancellationError()))
        }
    }

    func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask, didOpenWithProtocol protocol: String?) {
        finish(.success(()))
    }

    func urlSession(
        _ session: URLSession,
        webSocketTask: URLSessionWebSocketTask,
        didCloseWith closeCode: URLSessionWebSocketTask.CloseCode,
        reason: Data?
    ) {
        complete()
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?) {
        complete()
        finish(.failure(error ?? URLError(.badServerResponse)))
    }

    private func wait(_ continuation: CheckedContinuation<Void, any Error>) {
        let finished: Result<Void, any Error>? = lock.withLock {
            if outcome == nil {
                waiter = continuation
            }
            return outcome
        }
        if let finished {
            continuation.resume(with: finished)
        }
    }

    private func finish(_ result: Result<Void, any Error>) {
        let waiting: CheckedContinuation<Void, any Error>? = lock.withLock {
            guard outcome == nil else {
                return nil
            }
            outcome = result
            defer { waiter = nil }
            return waiter
        }
        waiting?.resume(with: result)
    }
}
