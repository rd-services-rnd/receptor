import Foundation

public struct PushWakeConfig: Equatable, Hashable, Sendable {
    public var connectTimeoutMs: Int64
    public var initialWakeIdleMs: Int64
    public var postRequestIdleMs: Int64
    public var defaultBackgroundBudgetMs: Int64
    public var closeSafetyMarginMs: Int64
    public var initialBackoffMs: Int64
    public var maxBackoffMs: Int64
    public var maxBackgroundConnectAttempts: Int

    public init(
        connectTimeoutMs: Int64 = 15_000,
        initialWakeIdleMs: Int64 = 5_000,
        postRequestIdleMs: Int64 = 10_000,
        defaultBackgroundBudgetMs: Int64 = 25_000,
        closeSafetyMarginMs: Int64 = 3_000,
        initialBackoffMs: Int64 = 2_000,
        maxBackoffMs: Int64 = 300_000,
        maxBackgroundConnectAttempts: Int = 2
    ) {
        self.connectTimeoutMs = connectTimeoutMs
        self.initialWakeIdleMs = initialWakeIdleMs
        self.postRequestIdleMs = postRequestIdleMs
        self.defaultBackgroundBudgetMs = defaultBackgroundBudgetMs
        self.closeSafetyMarginMs = closeSafetyMarginMs
        self.initialBackoffMs = initialBackoffMs
        self.maxBackoffMs = maxBackoffMs
        self.maxBackgroundConnectAttempts = maxBackgroundConnectAttempts
    }
}

public enum PushWakePhase: Equatable, Hashable, Sendable {
    case sleeping
    case connecting
    case serving
    case closing
    case paused
    case retired
}

public enum PushWakeTimerKind: CaseIterable, Equatable, Hashable, Sendable {
    case connectTimeout
    case idleTimeout
    case backgroundBudget
    case reconnectBackoff
}

public enum PushWakeOutcome: Equatable, Hashable, Sendable {
    case served
    case idle
    case noData
    case failed
    case paused
    case retired
}

public enum PushWakeCloseTarget: Equatable, Hashable, Sendable {
    case sleeping
    case paused
    case retired
    case reconnecting
}

public enum PushWakeEvent: Equatable, Sendable {
    case pushReceived(PushWakeSignal, budgetMs: Int64?)
    case foregroundEntered
    case backgroundEntered(budgetMs: Int64?)
    case webSocketConnected
    case webSocketDisconnected(closeCode: Int?, isUnauthorized: Bool)
    case requestStarted(id: String)
    case requestFinished(id: String)
    case approvalRequired(requestId: String)
    case timerFired(PushWakeTimerKind)
    case backgroundBudgetExpiring
    case networkSignal(isReconnect: Bool)
    case ownerPaused
    case ownerResumed
    case enrolmentChanged(isEnrolled: Bool)
}

public enum PushWakeAction: Equatable, Sendable {
    case connectWebSocket(wakeId: String?)
    case closeWebSocket(code: Int, reason: String)
    case cancelActiveRequests
    case scheduleTimer(kind: PushWakeTimerKind, deadlineMs: Int64)
    case cancelTimer(kind: PushWakeTimerKind)
    case notifyOwnerForApproval(requestId: String)
    case finishBackgroundWake(wakeId: String, outcome: PushWakeOutcome)
    case forgetEnrolment
}
