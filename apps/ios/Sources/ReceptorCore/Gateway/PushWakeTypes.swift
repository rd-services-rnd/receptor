import Foundation

public struct PushWakeConfig: Equatable, Hashable, Sendable {
    public var connectTimeoutMs: Int64
    public var defaultBackgroundBudgetMs: Int64
    public var closeSafetyMarginMs: Int64
    public var initialBackoffMs: Int64
    public var maxBackoffMs: Int64

    private static let backgroundRetryWaitsMs: [Int64] = [500, 1_000]
    private static let longestBackgroundRetryWaitMs: Int64 = 2_000

    public init(
        connectTimeoutMs: Int64 = 15_000,
        defaultBackgroundBudgetMs: Int64 = 25_000,
        closeSafetyMarginMs: Int64 = 3_000,
        initialBackoffMs: Int64 = 2_000,
        maxBackoffMs: Int64 = 300_000
    ) {
        self.connectTimeoutMs = connectTimeoutMs
        self.defaultBackgroundBudgetMs = defaultBackgroundBudgetMs
        self.closeSafetyMarginMs = closeSafetyMarginMs
        self.initialBackoffMs = initialBackoffMs
        self.maxBackoffMs = maxBackoffMs
    }

    public static func getBackgroundRetryWaitMs(afterFailures failures: Int) -> Int64 {
        backgroundRetryWaitsMs.indices.contains(failures) ? backgroundRetryWaitsMs[failures] : longestBackgroundRetryWaitMs
    }
}

public enum PushWakePhase: Equatable, Hashable, Sendable {
    case sleeping
    case connecting
    case retrying
    case serving
    case closing
    case paused
    case retired
}

public enum PushWakeTimerKind: CaseIterable, Equatable, Hashable, Sendable {
    case connectTimeout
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
    case signInRefused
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
