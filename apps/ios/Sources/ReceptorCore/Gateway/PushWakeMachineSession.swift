import Foundation

extension PushWakeMachine {
    mutating func handlePushReceived(
        _ signal: PushWakeSignal,
        budgetMs: Int64?,
        nowMs: Int64,
        into actions: inout [PushWakeAction]
    ) {
        if phase == .retired {
            actions.append(.finishBackgroundWake(wakeId: signal.wakeId, outcome: .retired))
            return
        }
        if !isEnrolled {
            actions.append(.finishBackgroundWake(wakeId: signal.wakeId, outcome: .noData))
            return
        }
        if phase == .paused {
            actions.append(.finishBackgroundWake(wakeId: signal.wakeId, outcome: .paused))
            return
        }
        if isForeground {
            if phase == .sleeping {
                startConnect(wakeId: signal.wakeId, nowMs: nowMs, into: &actions)
            }
            let outcome: PushWakeOutcome = (servedRequestsInSession > 0 || !activeRequestIds.isEmpty) ? .served : .idle
            actions.append(.finishBackgroundWake(wakeId: signal.wakeId, outcome: outcome))
            return
        }
        let cutoff = computeBudgetCutoff(budgetMs: budgetMs, nowMs: nowMs)
        if cutoff <= nowMs {
            actions.append(.finishBackgroundWake(wakeId: signal.wakeId, outcome: .failed))
            return
        }
        switch phase {
        case .sleeping:
            isHeld = false
            appendPendingWake(signal.wakeId)
            backgroundDeadlineMs = cutoff
            backgroundConnectAttempts = 0
            servedRequestsInSession = 0
            startConnect(wakeId: signal.wakeId, nowMs: nowMs, into: &actions)
            scheduleTimer(.backgroundBudget, deadlineMs: cutoff, into: &actions)
        case .connecting:
            appendPendingWake(signal.wakeId)
            extendBackgroundBudget(to: cutoff, into: &actions)
        case .serving:
            appendPendingWake(signal.wakeId)
            extendBackgroundBudget(to: cutoff, into: &actions)
            if activeRequestIds.isEmpty {
                armIdleTimer(nowMs: nowMs, into: &actions)
            }
        case .closing:
            if closeTarget == .paused {
                actions.append(.finishBackgroundWake(wakeId: signal.wakeId, outcome: .paused))
            } else if closeTarget == .retired {
                actions.append(.finishBackgroundWake(wakeId: signal.wakeId, outcome: .retired))
            } else {
                appendPendingWake(signal.wakeId)
                extendBackgroundBudget(to: cutoff, into: &actions)
                closeTarget = .reconnecting
            }
        case .paused, .retired:
            break
        }
    }

    mutating func handleForegroundEntered(nowMs: Int64, into actions: inout [PushWakeAction]) {
        isForeground = true
        isHeld = false
        cancelTimerIfActive(.idleTimeout, into: &actions)
        cancelTimerIfActive(.backgroundBudget, into: &actions)
        backgroundDeadlineMs = nil
        let wakeOutcome: PushWakeOutcome = (servedRequestsInSession > 0 || !activeRequestIds.isEmpty) ? .served : .idle
        finishPendingWakes(outcome: wakeOutcome, into: &actions)
        if phase == .closing && closeTarget == .sleeping && isEnrolled {
            closeTarget = .reconnecting
        }
        if phase == .sleeping && isEnrolled {
            servedRequestsInSession = 0
            backgroundConnectAttempts = 0
            startConnect(wakeId: nil, nowMs: nowMs, into: &actions)
        }
    }

    mutating func handleBackgroundEntered(budgetMs: Int64?, nowMs: Int64, into actions: inout [PushWakeAction]) {
        isHeld = isHeld || isForeground
        isForeground = false
        cancelTimerIfActive(.reconnectBackoff, into: &actions)
        guard isEnrolled, phase != .sleeping, phase != .paused, phase != .retired else {
            return
        }
        let cutoff = computeBudgetCutoff(budgetMs: budgetMs, nowMs: nowMs)
        if phase == .closing {
            if cutoff <= nowMs {
                backgroundDeadlineMs = nil
                cancelTimerIfActive(.backgroundBudget, into: &actions)
                if closeTarget == .reconnecting {
                    closeTarget = .sleeping
                }
            } else if closeTarget == .reconnecting {
                backgroundDeadlineMs = cutoff
                scheduleTimer(.backgroundBudget, deadlineMs: cutoff, into: &actions)
            }
            return
        }
        if cutoff <= nowMs {
            backgroundDeadlineMs = nil
            closeForBackground(reason: PushWakeOpenWireNames.ProvisionalCloseReason.backgrounded, into: &actions)
            return
        }
        backgroundDeadlineMs = cutoff
        scheduleTimer(.backgroundBudget, deadlineMs: cutoff, into: &actions)
        if phase == .serving && activeRequestIds.isEmpty {
            armIdleTimer(nowMs: nowMs, into: &actions)
        }
    }

    mutating func handleWebSocketConnected(nowMs: Int64, into actions: inout [PushWakeAction]) {
        guard phase == .connecting else { return }
        phase = .serving
        cancelTimerIfActive(.connectTimeout, into: &actions)
        backoffMs = config.initialBackoffMs
        backgroundConnectAttempts = 0
        if !isForeground && activeRequestIds.isEmpty {
            armIdleTimer(nowMs: nowMs, into: &actions)
        }
    }

    mutating func handleRequestStarted(id: String, into actions: inout [PushWakeAction]) {
        guard phase == .serving || phase == .connecting else { return }
        if activeRequestIds.insert(id).inserted {
            servedRequestsInSession += 1
        }
        cancelTimerIfActive(.idleTimeout, into: &actions)
    }

    mutating func handleRequestFinished(id: String, nowMs: Int64, into actions: inout [PushWakeAction]) {
        activeRequestIds.remove(id)
        pendingApprovalRequestIds.remove(id)
        guard phase == .serving && !isForeground && activeRequestIds.isEmpty else { return }
        armIdleTimer(nowMs: nowMs, into: &actions)
    }

    mutating func handleApprovalRequired(requestId: String, into actions: inout [PushWakeAction]) {
        guard phase == .serving else { return }
        let inserted = pendingApprovalRequestIds.insert(requestId).inserted
        if inserted && !isForeground {
            actions.append(.notifyOwnerForApproval(requestId: requestId))
        }
    }

    mutating func handleTimerFired(_ kind: PushWakeTimerKind, nowMs: Int64, into actions: inout [PushWakeAction]) {
        activeTimers.remove(kind)
        switch kind {
        case .idleTimeout:
            guard phase == .serving && !isForeground && activeRequestIds.isEmpty else { return }
            phase = .closing
            closeTarget = .sleeping
            actions.append(.closeWebSocket(
                code: PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose,
                reason: PushWakeOpenWireNames.ProvisionalCloseReason.idle
            ))
        case .backgroundBudget:
            handleBackgroundBudgetExpiring(into: &actions)
        case .connectTimeout:
            handleConnectTimeout(nowMs: nowMs, into: &actions)
        case .reconnectBackoff:
            guard phase == .sleeping && isForeground && isEnrolled else { return }
            servedRequestsInSession = 0
            startConnect(wakeId: nil, nowMs: nowMs, into: &actions)
        }
    }

    mutating func handleConnectTimeout(nowMs: Int64, into actions: inout [PushWakeAction]) {
        guard phase == .connecting else { return }
        if !isForeground {
            if isEnrolled,
               backgroundConnectAttempts < config.maxBackgroundConnectAttempts,
               let deadline = backgroundDeadlineMs,
               nowMs < deadline {
                backgroundConnectAttempts += 1
                actions.append(.closeWebSocket(
                    code: PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose,
                    reason: PushWakeOpenWireNames.ProvisionalCloseReason.idle
                ))
                startConnect(wakeId: pendingWakeIds.last, nowMs: nowMs, into: &actions)
                return
            }
            cancelAllTimers(into: &actions)
            phase = .sleeping
            backgroundDeadlineMs = nil
            actions.append(.closeWebSocket(
                code: PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose,
                reason: PushWakeOpenWireNames.ProvisionalCloseReason.backgroundBudget
            ))
            finishPendingWakes(outcome: .failed, into: &actions)
            return
        }
        cancelAllTimers(into: &actions)
        phase = .sleeping
        actions.append(.closeWebSocket(
            code: PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose,
            reason: PushWakeOpenWireNames.ProvisionalCloseReason.idle
        ))
        if isEnrolled {
            scheduleBackoffReconnect(nowMs: nowMs, into: &actions)
        }
    }

    mutating func handleBackgroundBudgetExpiring(into actions: inout [PushWakeAction]) {
        guard !isForeground else { return }
        cancelTimerIfActive(.backgroundBudget, into: &actions)
        if phase == .closing {
            if !isForeground && closeTarget == .reconnecting {
                closeTarget = .sleeping
                backgroundDeadlineMs = nil
            }
            return
        }
        guard phase == .connecting || phase == .serving else { return }
        closeForBackground(reason: PushWakeOpenWireNames.ProvisionalCloseReason.backgroundBudget, into: &actions)
    }
}
