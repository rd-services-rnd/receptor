import Foundation

public struct CallDeadline: Sendable, Equatable {
    public static let callMs: Int64 = 55_000
    public static let leastAnswerMs: Int64 = 20_000

    public let endsAtMs: Int64

    public init(arrivedAtMs: Int64) {
        endsAtMs = arrivedAtMs + Self.callMs
    }

    private init(endsAtMs: Int64) {
        self.endsAtMs = endsAtMs
    }

    public func reserving(_ ms: Int64) -> CallDeadline {
        CallDeadline(endsAtMs: endsAtMs - ms)
    }

    public func hasTimeToAnswer(nowMs: Int64) -> Bool {
        endsAtMs - nowMs >= Self.leastAnswerMs
    }

    public func isOver(nowMs: Int64) -> Bool {
        nowMs >= endsAtMs
    }

    public func findInTime<Value: Sendable, Failure: Error>(
        clock: any Clock,
        work: @escaping @Sendable () async throws(Failure) -> Value
    ) async throws(Failure) -> Value? {
        guard !isOver(nowMs: clock.nowMs()) else {
            return nil
        }
        let (answers, sender) = AsyncStream.makeStream(of: Result<Value, Failure>?.self, bufferingPolicy: .bufferingOldest(1))
        let working = Task {
            do throws(Failure) {
                sender.yield(.success(try await work()))
            } catch {
                sender.yield(.failure(error))
            }
        }
        let leftMs = max(0, endsAtMs - clock.nowMs())
        let timer = Task {
            do {
                try await Task.sleep(for: .milliseconds(leftMs))
            } catch {
                return
            }
            sender.yield(nil)
        }
        defer {
            working.cancel()
            timer.cancel()
        }
        var iterator = answers.makeAsyncIterator()
        guard let answer = await iterator.next(), let result = answer, !isOver(nowMs: clock.nowMs()) else {
            return nil
        }
        return try result.get()
    }

    public static func buildTooLateToAsk(ownerName: String) -> CommandFailure {
        Reasons.fail(
            .noAnswer,
            "\(ownerName) had too little time left to answer on the phone. Nothing was done.",
            hint: "If iOS asked about access, that is answered now. Send the call again."
        )
    }

    public static func buildOver() -> CommandFailure {
        Reasons.fail(
            .noAnswer,
            "The call ran out of time. Nothing was done.",
            hint: "If iOS is asking about access on the phone, send the call again once that is answered."
        )
    }
}
