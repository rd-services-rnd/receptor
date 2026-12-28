import Foundation

public actor PushWakeDriver {
    private static let busyRetryMs: Int64 = 1_000

    private struct ScheduledTimer {
        let generation: UInt64
        let task: Task<Void, Never>
    }

    private enum Step: Sendable {
        case event(PushWakeEvent)
        case receivedPush(PushWakeSignal, Int64, ContinuousClock.Instant)
        case linkState(HostedLinkState)
        case timerElapsed(PushWakeTimerKind, generation: UInt64)
    }

    private var history = WakeHistory()
    private let recordConnection: ConnectionRecorder?
    private var machine: PushWakeMachine
    private let link: any PushWakeLinkPort
    private let clock: any Clock
    private let sleeper: any GatewaySleeper
    private let recordFailure: FailureRecorder
    private let onReport: (@Sendable (PushWakeReport) async -> Void)?
    private var timers: [PushWakeTimerKind: ScheduledTimer] = [:]
    private var nextTimerGeneration: UInt64 = 0
    private var lastStep: Task<Void, Never>?

    public init(
        machine: PushWakeMachine,
        link: any PushWakeLinkPort,
        clock: any Clock,
        sleeper: any GatewaySleeper,
        recordFailure: @escaping FailureRecorder,
        recordConnection: ConnectionRecorder? = nil,
        onReport: (@Sendable (PushWakeReport) async -> Void)? = nil
    ) {
        self.recordConnection = recordConnection
        self.machine = machine
        self.link = link
        self.clock = clock
        self.sleeper = sleeper
        self.recordFailure = recordFailure
        self.onReport = onReport
    }

    public var phase: PushWakePhase {
        machine.phase
    }

    public func handle(_ event: PushWakeEvent) async {
        await runInOrder(.event(event))
    }

    public func handleReceivedPush(_ signal: PushWakeSignal, budgetMs: Int64, receivedAt: ContinuousClock.Instant) async {
        await runInOrder(.receivedPush(signal, budgetMs, receivedAt))
    }

    public func handle(linkState: HostedLinkState) async {
        await runInOrder(.linkState(linkState))
    }

    private func runInOrder(_ step: Step) async {
        let previous = lastStep
        let current = Task {
            await previous?.value
            await self.run(step)
        }
        lastStep = current
        await current.value
    }

    private func run(_ step: Step) async {
        guard let event = findEvent(for: step) else {
            return
        }
        if let recordConnection {
            if case .receivedPush(_, _, let receivedAt) = step {
                history.observe(event, phase: machine.phase, receivedAt: receivedAt, record: recordConnection)
            } else {
                history.observe(event, phase: machine.phase, record: recordConnection)
            }
        }
        let actions = machine.handle(event, atMs: clock.nowMs())
        for action in actions {
            await run(action)
        }
    }

    private func findEvent(for step: Step) -> PushWakeEvent? {
        switch step {
        case .receivedPush(let signal, let budgetMs, _):
            return .pushReceived(signal, budgetMs: budgetMs)
        case .event(let event):
            return event
        case .linkState(let state):
            return PushWakeEvent.find(from: state, phase: machine.phase)
        case .timerElapsed(let kind, let generation):
            guard timers[kind]?.generation == generation else {
                return nil
            }
            timers[kind] = nil
            return .timerFired(kind)
        }
    }

    private func run(_ action: PushWakeAction) async {
        switch action {
        case .connectWebSocket(let wakeId):
            await link.connect(wakeId: wakeId)
        case .closeWebSocket(let code, let reason):
            let backgroundClose = !machine.isForeground && machine.closeTarget == .sleeping
            await link.close(code: code, reason: reason, historyReason: backgroundClose ? .backgrounded : .stopped)
        case .cancelActiveRequests:
            await link.cancelActiveRequests()
        case .scheduleTimer(let kind, let deadlineMs):
            scheduleTimer(kind, deadlineMs: deadlineMs)
        case .cancelTimer(let kind):
            cancelTimer(kind)
        case .notifyOwnerForApproval(let requestId):
            await link.notifyOwnerForApproval(requestId: requestId)
        case .finishBackgroundWake(let wakeId, let outcome):
            await report(.wakeFinished(wakeId: wakeId, outcome: outcome))
        case .forgetEnrolment:
            await report(.enrolmentForgotten)
        }
    }

    private func report(_ report: PushWakeReport) async {
        guard let onReport else {
            recordFailure("Push wake report dropped without a listener")
            return
        }
        await onReport(report)
    }

    private func scheduleTimer(_ kind: PushWakeTimerKind, deadlineMs: Int64) {
        cancelTimer(kind)
        nextTimerGeneration &+= 1
        let generation = nextTimerGeneration
        let delayMs = max(0, deadlineMs - clock.nowMs())
        let task = Task { [sleeper, recordFailure] in
            do {
                try await sleeper.sleep(milliseconds: delayMs)
            } catch is CancellationError {
                return
            } catch {
                recordFailure("Push wake timer sleep failed")
            }
            if kind == .idleTimeout {
                guard timers[kind]?.generation == generation else { return }
                let idle = await link.canCloseIdleConnection()
                guard timers[kind]?.generation == generation else { return }
                if !idle {
                    let retry = clock.nowMs() + Self.busyRetryMs
                    if let deadline = machine.backgroundDeadlineMs, retry < deadline {
                        scheduleTimer(kind, deadlineMs: retry)
                    }
                    return
                }
            }
            await self.runInOrder(.timerElapsed(kind, generation: generation))
        }
        timers[kind] = ScheduledTimer(generation: generation, task: task)
    }

    private func cancelTimer(_ kind: PushWakeTimerKind) {
        timers.removeValue(forKey: kind)?.task.cancel()
    }
}
