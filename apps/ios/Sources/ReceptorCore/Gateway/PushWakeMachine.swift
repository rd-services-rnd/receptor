import Foundation

public struct PushWakeMachine: Equatable, Sendable {
    public let config: PushWakeConfig
    public internal(set) var phase: PushWakePhase
    public internal(set) var isForeground: Bool
    public internal(set) var isEnrolled: Bool
    public internal(set) var pendingWakeIds: [String]
    public internal(set) var activeRequestIds: Set<String>
    public internal(set) var pendingApprovalRequestIds: Set<String>
    public internal(set) var backgroundDeadlineMs: Int64?
    public internal(set) var servedRequestsInSession: Int
    public internal(set) var backoffMs: Int64
    public internal(set) var connectTries: Int
    var failuresSinceNetworkChange: Int
    var connectDeadlineMs: Int64?
    public internal(set) var closeTarget: PushWakeCloseTarget?
    var activeTimers: Set<PushWakeTimerKind>

    public init(
        config: PushWakeConfig = PushWakeConfig(),
        phase: PushWakePhase = .sleeping,
        isForeground: Bool = false,
        isEnrolled: Bool = true
    ) {
        self.config = config
        self.phase = phase
        self.isForeground = isForeground
        self.isEnrolled = isEnrolled
        self.pendingWakeIds = []
        self.activeRequestIds = []
        self.pendingApprovalRequestIds = []
        self.backgroundDeadlineMs = nil
        self.servedRequestsInSession = 0
        self.backoffMs = config.initialBackoffMs
        self.connectTries = 0
        self.failuresSinceNetworkChange = 0
        self.connectDeadlineMs = nil
        self.closeTarget = nil
        self.activeTimers = []
    }

    var servedWakeIds: [String] {
        phase == .serving && servedRequestsInSession > 0 ? pendingWakeIds : []
    }

    public mutating func handle(_ event: PushWakeEvent, atMs nowMs: Int64) -> [PushWakeAction] {
        var actions: [PushWakeAction] = []
        switch event {
        case .pushReceived(let signal, let budgetMs):
            handlePushReceived(signal, budgetMs: budgetMs, nowMs: nowMs, into: &actions)
        case .foregroundEntered:
            handleForegroundEntered(nowMs: nowMs, into: &actions)
        case .backgroundEntered(let budgetMs):
            handleBackgroundEntered(budgetMs: budgetMs, nowMs: nowMs, into: &actions)
        case .webSocketConnected:
            handleWebSocketConnected(nowMs: nowMs, into: &actions)
        case .webSocketDisconnected(let closeCode, let isUnauthorized):
            handleWebSocketDisconnected(
                closeCode: closeCode,
                isUnauthorized: isUnauthorized,
                nowMs: nowMs,
                into: &actions
            )
        case .signInRefused:
            handleSignInRefused(nowMs: nowMs, into: &actions)
        case .requestStarted(let id):
            handleRequestStarted(id: id, into: &actions)
        case .requestFinished(let id):
            handleRequestFinished(id: id, nowMs: nowMs, into: &actions)
        case .approvalRequired(let requestId):
            handleApprovalRequired(requestId: requestId, into: &actions)
        case .timerFired(let kind):
            handleTimerFired(kind, nowMs: nowMs, into: &actions)
        case .backgroundBudgetExpiring:
            handleBackgroundBudgetExpiring(into: &actions)
        case .networkSignal(let isReconnect):
            handleNetworkSignal(isReconnect: isReconnect, nowMs: nowMs, into: &actions)
        case .ownerPaused:
            handleOwnerPaused(into: &actions)
        case .ownerResumed:
            handleOwnerResumed(nowMs: nowMs, into: &actions)
        case .enrolmentChanged(let enrolled):
            handleEnrolmentChanged(isEnrolled: enrolled, nowMs: nowMs, into: &actions)
        }
        return actions
    }

    mutating func startConnect(wakeId: String?, nowMs: Int64, into actions: inout [PushWakeAction]) {
        cancelTimerIfActive(.reconnectBackoff, into: &actions)
        phase = .connecting
        closeTarget = nil
        connectTries += 1
        actions.append(.connectWebSocket(wakeId: wakeId))
        let timeoutAtMs = nowMs + config.connectTimeoutMs
        scheduleTimer(.connectTimeout, deadlineMs: min(timeoutAtMs, connectDeadlineMs ?? timeoutAtMs), into: &actions)
    }

    mutating func closeIfOutOfTime(nowMs: Int64, into actions: inout [PushWakeAction]) {
        guard !isForeground, activeRequestIds.isEmpty, nowMs >= backgroundDeadlineMs ?? nowMs else { return }
        closeForBackground(reason: PushWakeOpenWireNames.ProvisionalCloseReason.backgroundBudget, into: &actions)
    }

    mutating func closeForBackground(reason: String, into actions: inout [PushWakeAction]) {
        cancelTimerIfActive(.connectTimeout, into: &actions)
        cancelActiveRequestsIfNeeded(into: &actions)
        phase = .closing
        closeTarget = .sleeping
        actions.append(.closeWebSocket(
            code: PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose,
            reason: reason
        ))
    }

    mutating func scheduleBackoffReconnect(nowMs: Int64, into actions: inout [PushWakeAction]) {
        scheduleTimer(.reconnectBackoff, deadlineMs: nowMs + backoffMs, into: &actions)
        backoffMs = min(backoffMs * 2, config.maxBackoffMs)
    }

    mutating func extendBackgroundBudget(to cutoff: Int64, into actions: inout [PushWakeAction]) {
        let current = backgroundDeadlineMs ?? cutoff
        let updated = max(current, cutoff)
        if backgroundDeadlineMs == nil || updated > current {
            backgroundDeadlineMs = updated
            scheduleTimer(.backgroundBudget, deadlineMs: updated, into: &actions)
        }
    }

    func computeBudgetCutoff(budgetMs: Int64?, nowMs: Int64) -> Int64 {
        let rawBudget = max(0, budgetMs ?? config.defaultBackgroundBudgetMs)
        return nowMs + rawBudget - config.closeSafetyMarginMs
    }

    mutating func appendPendingWake(_ wakeId: String) {
        if !pendingWakeIds.contains(wakeId) {
            pendingWakeIds.append(wakeId)
        }
    }

    mutating func finishPendingWakes(outcome: PushWakeOutcome, into actions: inout [PushWakeAction]) {
        for wakeId in pendingWakeIds {
            actions.append(.finishBackgroundWake(wakeId: wakeId, outcome: outcome))
        }
        pendingWakeIds.removeAll()
        connectDeadlineMs = nil
    }

    mutating func cancelActiveRequestsIfNeeded(into actions: inout [PushWakeAction]) {
        if !activeRequestIds.isEmpty {
            actions.append(.cancelActiveRequests)
            activeRequestIds.removeAll()
        }
        pendingApprovalRequestIds.removeAll()
    }

    mutating func scheduleTimer(_ kind: PushWakeTimerKind, deadlineMs: Int64, into actions: inout [PushWakeAction]) {
        activeTimers.insert(kind)
        actions.append(.scheduleTimer(kind: kind, deadlineMs: deadlineMs))
    }

    mutating func cancelTimerIfActive(_ kind: PushWakeTimerKind, into actions: inout [PushWakeAction]) {
        if activeTimers.remove(kind) != nil {
            actions.append(.cancelTimer(kind: kind))
        }
    }

    mutating func cancelAllTimers(into actions: inout [PushWakeAction]) {
        for kind in PushWakeTimerKind.allCases where activeTimers.remove(kind) != nil {
            actions.append(.cancelTimer(kind: kind))
        }
    }
}
