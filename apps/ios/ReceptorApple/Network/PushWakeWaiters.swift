import ReceptorCore

@MainActor
final class PushWakeWaiters {
    private struct Waiter {
        let wakeId: String
        let answer: CheckedContinuation<PushWakeOutcome?, Never>
    }

    private var pending: [ObjectIdentifier: Waiter] = [:]
    var isEmpty: Bool { pending.isEmpty }

    func canClose(isForeground: Bool, leaving: BackgroundGrace) -> Bool {
        !isForeground && isEmpty && !leaving.isHolding
    }

    func isPending(_ wakeId: String, startedBy grace: BackgroundGrace) -> Bool {
        pending[ObjectIdentifier(grace)]?.wakeId == wakeId
    }

    func wait(
        for wakeId: String,
        grace: BackgroundGrace,
        start: @MainActor () -> Void
    ) async -> PushWakeOutcome? {
        guard !grace.expired else { return nil }
        return await withCheckedContinuation { answer in
            let key = ObjectIdentifier(grace)
            pending[key] = Waiter(wakeId: wakeId, answer: answer)
            start()
        }
    }

    func finishAll() {
        let waiting = pending.values
        pending.removeAll()
        for waiter in waiting { waiter.answer.resume(returning: .noData) }
    }

    func finish(_ wakeId: String, outcome: PushWakeOutcome) {
        for (key, waiter) in pending where waiter.wakeId == wakeId {
            pending.removeValue(forKey: key)?.answer.resume(returning: outcome)
        }
    }

    @discardableResult
    func expire(_ key: ObjectIdentifier, beforeLastAnswer: () -> Void = {}) -> Bool {
        guard let waiter = pending.removeValue(forKey: key) else { return false }
        if isEmpty { beforeLastAnswer() }
        waiter.answer.resume(returning: nil)
        return isEmpty
    }
}
