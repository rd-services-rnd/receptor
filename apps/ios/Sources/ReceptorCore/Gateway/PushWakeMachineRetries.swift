import Foundation

extension PushWakeMachine {
    func canRetryInBackground(atMs nowMs: Int64) -> Bool {
        guard !isForeground, isEnrolled, let backgroundDeadlineMs else { return false }
        return nowMs < min(backgroundDeadlineMs, connectDeadlineMs ?? backgroundDeadlineMs)
    }

    mutating func waitToRetry(nowMs: Int64, into actions: inout [PushWakeAction]) {
        cancelTimerIfActive(.connectTimeout, into: &actions)
        phase = .retrying
        let retryAtMs = nowMs + PushWakeConfig.getBackgroundRetryWaitMs(afterFailures: failuresSinceNetworkChange)
        failuresSinceNetworkChange += 1
        scheduleTimer(.reconnectBackoff, deadlineMs: min(retryAtMs, connectDeadlineMs ?? retryAtMs), into: &actions)
    }

    mutating func retryOrGiveUp(nowMs: Int64, into actions: inout [PushWakeAction]) {
        guard canRetryInBackground(atMs: nowMs) else {
            giveUpConnecting(into: &actions)
            return
        }
        startConnect(wakeId: pendingWakeIds.last, nowMs: nowMs, into: &actions)
    }

    mutating func giveUpConnecting(into actions: inout [PushWakeAction]) {
        cancelAllTimers(into: &actions)
        phase = .sleeping
        backgroundDeadlineMs = nil
        finishPendingWakes(outcome: .failed, into: &actions)
    }

    mutating func handleSignInRefused(nowMs: Int64, into actions: inout [PushWakeAction]) {
        guard !isForeground, phase == .connecting else {
            handleWebSocketDisconnected(closeCode: nil, isUnauthorized: false, nowMs: nowMs, into: &actions)
            return
        }
        giveUpConnecting(into: &actions)
    }

    mutating func handleBackgroundNetworkSignal(nowMs: Int64, into actions: inout [PushWakeAction]) {
        failuresSinceNetworkChange = 0
        if phase == .retrying {
            retryOrGiveUp(nowMs: nowMs, into: &actions)
        }
    }

    mutating func joinConnectDeadline(_ deadlineMs: Int64?) {
        guard let current = connectDeadlineMs, let deadlineMs else {
            connectDeadlineMs = nil
            return
        }
        connectDeadlineMs = max(current, deadlineMs)
    }
}
