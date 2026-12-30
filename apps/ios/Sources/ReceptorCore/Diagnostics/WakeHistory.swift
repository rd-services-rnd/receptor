import Foundation

struct WakeHistory {
    private var push: ContinuousClock.Instant?
    private var budgetStart: ContinuousClock.Instant?

    mutating func observe(
        _ event: PushWakeEvent,
        phase: PushWakePhase,
        tries: Int? = nil,
        receivedAt: ContinuousClock.Instant? = nil,
        now: ContinuousClock.Instant = .now,
        record: ConnectionRecorder
    ) {
        switch event {
        case .pushReceived:
            if receivedAt == nil { record(.wakeChanged(wake: .pushReceived, afterMs: 0)) }
            let start = receivedAt ?? now
            budgetStart = start
            push = phase == .paused || phase == .retired || phase == .serving ? nil : start
            if phase == .serving { record(.wakeChanged(wake: .connected, afterMs: 0)) }
        case .webSocketConnected where phase == .connecting:
            if let push {
                record(.wakeChanged(wake: .connected, afterMs: push.elapsedMs(until: now), tries: tries))
                self.push = nil
            }
        case .backgroundEntered:
            push = nil
            budgetStart = now
        case .foregroundEntered:
            budgetStart = nil
            push = nil
        case .backgroundBudgetExpiring, .timerFired(.backgroundBudget):
            if let start = budgetStart {
                let unconnectedTries = push == nil ? nil : tries
                record(.wakeChanged(wake: .backgroundTimeEnded, afterMs: start.elapsedMs(until: now), tries: unconnectedTries))
            }
            budgetStart = nil
            push = nil
        case .ownerPaused, .enrolmentChanged:
            push = nil
        default:
            break
        }
    }

    mutating func observe(
        _ actions: [PushWakeAction],
        tries: Int,
        now: ContinuousClock.Instant = .now,
        record: ConnectionRecorder
    ) {
        guard let push, actions.contains(where: \.isFailedWake) else { return }
        record(.wakeChanged(wake: .notConnected, afterMs: push.elapsedMs(until: now), tries: tries))
        self.push = nil
    }
}

private extension PushWakeAction {
    var isFailedWake: Bool {
        guard case .finishBackgroundWake(_, .failed) = self else { return false }
        return true
    }
}
