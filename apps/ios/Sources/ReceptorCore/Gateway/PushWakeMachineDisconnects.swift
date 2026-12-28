import Foundation

extension PushWakeMachine {
    mutating func handleWebSocketDisconnected(
        closeCode: Int?,
        isUnauthorized: Bool,
        nowMs: Int64,
        into actions: inout [PushWakeAction]
    ) {
        if closeCode == PushWakeOpenWireNames.ProvisionalCloseCode.relayDeletedClose || isUnauthorized {
            retireFromRemote(into: &actions)
            return
        }
        if phase == .closing {
            completeControlledClose(nowMs: nowMs, into: &actions)
            return
        }
        guard phase == .connecting || phase == .serving else { return }
        cancelActiveRequestsIfNeeded(into: &actions)
        if !isForeground && isEnrolled,
           backgroundConnectAttempts < config.maxBackgroundConnectAttempts,
           let deadline = backgroundDeadlineMs,
           nowMs < deadline {
            cancelTimerIfActive(.connectTimeout, into: &actions)
            cancelTimerIfActive(.idleTimeout, into: &actions)
            backgroundConnectAttempts += 1
            startConnect(wakeId: pendingWakeIds.last, nowMs: nowMs, into: &actions)
            if !activeTimers.contains(.backgroundBudget) {
                scheduleTimer(.backgroundBudget, deadlineMs: deadline, into: &actions)
            }
            return
        }
        cancelAllTimers(into: &actions)
        if isForeground && isEnrolled {
            phase = .sleeping
            backgroundDeadlineMs = nil
            finishPendingWakes(outcome: servedRequestsInSession > 0 ? .served : .failed, into: &actions)
            scheduleBackoffReconnect(nowMs: nowMs, into: &actions)
            return
        }
        phase = isEnrolled ? .sleeping : .retired
        backgroundDeadlineMs = nil
        finishPendingWakes(outcome: isEnrolled ? .failed : .retired, into: &actions)
    }

    mutating func retireFromRemote(into actions: inout [PushWakeAction]) {
        let wasRetired = phase == .retired
        cancelAllTimers(into: &actions)
        cancelActiveRequestsIfNeeded(into: &actions)
        isEnrolled = false
        phase = .retired
        backgroundDeadlineMs = nil
        closeTarget = nil
        if !wasRetired {
            actions.append(.forgetEnrolment)
        }
        finishPendingWakes(outcome: .retired, into: &actions)
    }

    mutating func completeControlledClose(nowMs: Int64, into actions: inout [PushWakeAction]) {
        cancelActiveRequestsIfNeeded(into: &actions)
        let target = closeTarget ?? .sleeping
        closeTarget = nil
        if target == .reconnecting, !isForeground && isEnrolled, let deadline = backgroundDeadlineMs, nowMs < deadline {
            cancelTimerIfActive(.connectTimeout, into: &actions)
            cancelTimerIfActive(.idleTimeout, into: &actions)
            backgroundConnectAttempts = 0
            startConnect(wakeId: pendingWakeIds.last, nowMs: nowMs, into: &actions)
            if !activeTimers.contains(.backgroundBudget) {
                scheduleTimer(.backgroundBudget, deadlineMs: deadline, into: &actions)
            }
            return
        }
        cancelAllTimers(into: &actions)
        switch target {
        case .paused:
            phase = .paused
            backgroundDeadlineMs = nil
            finishPendingWakes(outcome: servedRequestsInSession > 0 ? .served : .paused, into: &actions)
        case .retired:
            phase = .retired
            isEnrolled = false
            backgroundDeadlineMs = nil
            actions.append(.forgetEnrolment)
            finishPendingWakes(outcome: servedRequestsInSession > 0 ? .served : .retired, into: &actions)
        case .sleeping:
            phase = .sleeping
            backgroundDeadlineMs = nil
            finishPendingWakes(outcome: servedRequestsInSession > 0 ? .served : .idle, into: &actions)
        case .reconnecting:
            if isForeground && isEnrolled {
                finishPendingWakes(outcome: servedRequestsInSession > 0 ? .served : .idle, into: &actions)
                backgroundDeadlineMs = nil
                servedRequestsInSession = 0
                backgroundConnectAttempts = 0
                startConnect(wakeId: nil, nowMs: nowMs, into: &actions)
            } else {
                phase = isEnrolled ? .sleeping : .retired
                backgroundDeadlineMs = nil
                finishPendingWakes(
                    outcome: isEnrolled ? (servedRequestsInSession > 0 ? .served : .idle) : .retired,
                    into: &actions
                )
            }
        }
    }

    mutating func handleNetworkSignal(isReconnect: Bool, nowMs: Int64, into actions: inout [PushWakeAction]) {
        guard isForeground && isEnrolled else { return }
        if phase == .serving && isReconnect {
            cancelAllTimers(into: &actions)
            cancelActiveRequestsIfNeeded(into: &actions)
            phase = .closing
            closeTarget = .reconnecting
            actions.append(.closeWebSocket(
                code: PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose,
                reason: PushWakeOpenWireNames.ProvisionalCloseReason.idle
            ))
            return
        }
        if phase == .sleeping && activeTimers.contains(.reconnectBackoff) {
            backoffMs = config.initialBackoffMs
            cancelTimerIfActive(.reconnectBackoff, into: &actions)
            servedRequestsInSession = 0
            startConnect(wakeId: nil, nowMs: nowMs, into: &actions)
        }
    }

    mutating func handleOwnerPaused(into actions: inout [PushWakeAction]) {
        guard phase != .retired && phase != .paused else { return }
        if phase == .sleeping {
            cancelAllTimers(into: &actions)
            phase = .paused
            backgroundDeadlineMs = nil
            finishPendingWakes(outcome: .paused, into: &actions)
            return
        }
        if phase == .closing {
            if closeTarget != .retired {
                closeTarget = .paused
            }
            return
        }
        cancelTimerIfActive(.connectTimeout, into: &actions)
        cancelTimerIfActive(.idleTimeout, into: &actions)
        cancelActiveRequestsIfNeeded(into: &actions)
        phase = .closing
        closeTarget = .paused
        actions.append(.closeWebSocket(
            code: PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose,
            reason: PushWakeOpenWireNames.ProvisionalCloseReason.ownerPaused
        ))
    }

    mutating func handleOwnerResumed(nowMs: Int64, into actions: inout [PushWakeAction]) {
        if phase == .closing && closeTarget == .paused {
            if isEnrolled {
                closeTarget = isForeground ? .reconnecting : .sleeping
            } else {
                closeTarget = .retired
            }
            return
        }
        guard phase == .paused else { return }
        guard isEnrolled else {
            phase = .retired
            return
        }
        backoffMs = config.initialBackoffMs
        backgroundConnectAttempts = 0
        closeTarget = nil
        if isForeground {
            servedRequestsInSession = 0
            startConnect(wakeId: nil, nowMs: nowMs, into: &actions)
        } else {
            phase = .sleeping
        }
    }

    mutating func handleEnrolmentChanged(isEnrolled: Bool, nowMs: Int64, into actions: inout [PushWakeAction]) {
        self.isEnrolled = isEnrolled
        if !isEnrolled {
            guard phase != .retired else { return }
            if phase == .sleeping || phase == .paused {
                cancelAllTimers(into: &actions)
                phase = .retired
                backgroundDeadlineMs = nil
                closeTarget = nil
                actions.append(.forgetEnrolment)
                finishPendingWakes(outcome: .retired, into: &actions)
                return
            }
            if phase == .closing {
                closeTarget = .retired
                return
            }
            cancelTimerIfActive(.connectTimeout, into: &actions)
            cancelTimerIfActive(.idleTimeout, into: &actions)
            cancelActiveRequestsIfNeeded(into: &actions)
            phase = .closing
            closeTarget = .retired
            actions.append(.closeWebSocket(
                code: PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose,
                reason: PushWakeOpenWireNames.ProvisionalCloseReason.idle
            ))
            return
        }
        backoffMs = config.initialBackoffMs
        backgroundConnectAttempts = 0
        if phase == .closing && closeTarget == .retired {
            closeTarget = isForeground ? .reconnecting : .sleeping
            return
        }
        if phase == .retired {
            phase = .sleeping
            closeTarget = nil
        }
        if phase == .sleeping && isForeground {
            servedRequestsInSession = 0
            startConnect(wakeId: nil, nowMs: nowMs, into: &actions)
        }
    }
}
