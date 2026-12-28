import Synchronization

final class FirstAnswer<Answer: Sendable>: Sendable {
    private let continuation: Mutex<CheckedContinuation<Answer, Never>?>

    private init(_ continuation: CheckedContinuation<Answer, Never>) {
        self.continuation = Mutex(continuation)
    }

    static func wait(
        isolation: isolated (any Actor)? = #isolation,
        _ start: (_ answer: @escaping @Sendable (Answer) -> Void) -> Void
    ) async -> Answer {
        await withCheckedContinuation { continuation in
            let first = FirstAnswer(continuation)
            start { first.take($0) }
        }
    }

    private func take(_ answer: Answer) {
        let waiting = continuation.withLock { waiting in
            defer { waiting = nil }
            return waiting
        }
        guard let waiting else {
            AppLog.record(.laterAnswerIgnored)
            return
        }
        waiting.resume(returning: answer)
    }
}
