import ReceptorCore

@MainActor
final class PushWakeWaiters {
    private struct Waiter {
        let wakeId: String
        let first: ObjectIdentifier
        let answer: CheckedContinuation<PushWakeOutcome?, Never>
    }

    private var pending: [ObjectIdentifier: Waiter] = [:]
    var isEmpty: Bool { pending.isEmpty }

    func isPending(_ wakeId: String, startedBy grace: BackgroundGrace) -> Bool {
        pending.values.contains { $0.wakeId == wakeId && $0.first == ObjectIdentifier(grace) }
    }

    func wait(
        for wakeId: String,
        grace: BackgroundGrace,
        start: @MainActor () -> Void
    ) async -> PushWakeOutcome? {
        guard !grace.expired else { return nil }
        return await withCheckedContinuation { answer in
            let key = ObjectIdentifier(grace)
            let joined = pending.values.first { $0.wakeId == wakeId }
            pending[key] = Waiter(wakeId: wakeId, first: joined?.first ?? key, answer: answer)
            if joined == nil { start() }
        }
    }

    func finish(_ wakeId: String, outcome: PushWakeOutcome) {
        for (key, waiter) in pending where waiter.wakeId == wakeId {
            pending.removeValue(forKey: key)?.answer.resume(returning: outcome)
        }
    }

    func expire(_ key: ObjectIdentifier) -> Bool {
        guard let waiter = pending.removeValue(forKey: key) else { return false }
        waiter.answer.resume(returning: nil)
        return isEmpty
    }
}
