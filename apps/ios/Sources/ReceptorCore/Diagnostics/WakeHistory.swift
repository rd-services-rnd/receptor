import Foundation

struct WakeHistory {
    private var push: ContinuousClock.Instant?
    private var budgetStart: ContinuousClock.Instant?

    mutating func observe(
        _ event: PushWakeEvent,
        phase: PushWakePhase,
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
                record(.wakeChanged(wake: .connected, afterMs: push.elapsedMs(until: now)))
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
                record(.wakeChanged(wake: .backgroundTimeEnded, afterMs: start.elapsedMs(until: now)))
            }
            budgetStart = nil
            push = nil
        case .ownerPaused, .enrolmentChanged, .timerFired(.idleTimeout):
            push = nil
        default:
            break
        }
    }
}
