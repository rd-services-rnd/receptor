import Foundation
import Testing
@testable import ReceptorCore

@Suite struct PushWakeMachineLifecycleTests {
    @Test func foregroundAndBackgroundTransitionsManageSocketAndWakes() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: nil), atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 500)
        _ = machine.handle(.approvalRequired(requestId: "a1"), atMs: 600)

        let fgActions = machine.handle(.foregroundEntered, atMs: 1_000)
        #expect(machine.isForeground)
        #expect(machine.backgroundDeadlineMs == nil)
        #expect(fgActions == [
            .cancelTimer(kind: .idleTimeout),
            .cancelTimer(kind: .backgroundBudget),
            .finishBackgroundWake(wakeId: "w1", outcome: .idle),
        ])

        #expect(machine.handle(.approvalRequired(requestId: "a2"), atMs: 1_200) == [])

        let bgActions = machine.handle(.backgroundEntered(budgetMs: 25_000), atMs: 2_000)
        #expect(!machine.isForeground)
        #expect(machine.backgroundDeadlineMs == 24_000)
        #expect(bgActions == [
            .scheduleTimer(kind: .backgroundBudget, deadlineMs: 24_000),
            .scheduleTimer(kind: .idleTimeout, deadlineMs: 7_000),
        ])

        _ = machine.handle(.foregroundEntered, atMs: 3_000)
        let zeroBudgetBg = machine.handle(.backgroundEntered(budgetMs: 2_000), atMs: 4_000)
        #expect(machine.phase == .closing)
        #expect(zeroBudgetBg == [.closeWebSocket(code: 1000, reason: "backgrounded")])
    }

    @Test func foregroundEnteredFromSleepingConnectsAutomatically() {
        var machine = PushWakeMachine()
        let actions = machine.handle(.foregroundEntered, atMs: 1_000)
        #expect(machine.phase == .connecting)
        #expect(actions == [
            .connectWebSocket(wakeId: nil),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 16_000),
        ])
    }

    @Test func deletedClose4002AndUnauthorizedRetireMachine() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: nil), atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 1_000)
        _ = machine.handle(.requestStarted(id: "r1"), atMs: 1_500)

        let retiredActions = machine.handle(
            .webSocketDisconnected(closeCode: 4002, isUnauthorized: false),
            atMs: 2_000
        )
        #expect(machine.phase == .retired)
        #expect(!machine.isEnrolled)
        #expect(machine.activeRequestIds.isEmpty)
        #expect(retiredActions == [
            .cancelTimer(kind: .backgroundBudget),
            .cancelActiveRequests,
            .forgetEnrolment,
            .finishBackgroundWake(wakeId: "w1", outcome: .retired),
        ])

        var unauthMachine = PushWakeMachine(isForeground: true)
        _ = unauthMachine.handle(.foregroundEntered, atMs: 0)
        let unauthActions = unauthMachine.handle(
            .webSocketDisconnected(closeCode: 1008, isUnauthorized: true),
            atMs: 1_000
        )
        #expect(unauthMachine.phase == .retired)
        #expect(!unauthMachine.isEnrolled)
        #expect(unauthActions == [
            .cancelTimer(kind: .connectTimeout),
            .forgetEnrolment,
        ])
    }

    @Test func foregroundUnexpectedDisconnectUsesExponentialBackoffAndNetworkSignalResets() {
        var machine = PushWakeMachine(
            config: PushWakeConfig(initialBackoffMs: 2_000, maxBackoffMs: 6_000),
            isForeground: true
        )
        _ = machine.handle(.foregroundEntered, atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 500)
        _ = machine.handle(.requestStarted(id: "r1"), atMs: 600)

        let drop1 = machine.handle(.webSocketDisconnected(closeCode: 1006, isUnauthorized: false), atMs: 1_000)
        #expect(machine.phase == .sleeping)
        #expect(machine.backoffMs == 4_000)
        #expect(drop1 == [
            .cancelActiveRequests,
            .scheduleTimer(kind: .reconnectBackoff, deadlineMs: 3_000),
        ])

        let retry1 = machine.handle(.timerFired(.reconnectBackoff), atMs: 3_000)
        #expect(machine.phase == .connecting)
        #expect(retry1 == [
            .connectWebSocket(wakeId: nil),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 18_000),
        ])

        let drop2 = machine.handle(.webSocketDisconnected(closeCode: nil, isUnauthorized: false), atMs: 4_000)
        #expect(machine.backoffMs == 6_000)
        #expect(drop2 == [
            .cancelTimer(kind: .connectTimeout),
            .scheduleTimer(kind: .reconnectBackoff, deadlineMs: 8_000),
        ])

        let netReconnect = machine.handle(.networkSignal(isReconnect: false), atMs: 4_500)
        #expect(machine.backoffMs == 2_000)
        #expect(machine.phase == .connecting)
        #expect(netReconnect == [
            .cancelTimer(kind: .reconnectBackoff),
            .connectWebSocket(wakeId: nil),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 19_500),
        ])

        _ = machine.handle(.webSocketConnected, atMs: 5_000)
        let servingReconnect = machine.handle(.networkSignal(isReconnect: true), atMs: 6_000)
        #expect(machine.phase == .closing)
        #expect(servingReconnect == [.closeWebSocket(code: 1000, reason: "idle")])
        let afterClose = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 6_100)
        #expect(machine.phase == .connecting)
        #expect(afterClose == [
            .connectWebSocket(wakeId: nil),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 21_100),
        ])
    }

    @Test func backgroundUnexpectedDisconnectRetriesUpToMaxAttemptsThenFails() {
        var machine = PushWakeMachine(
            config: PushWakeConfig(maxBackgroundConnectAttempts: 2)
        )
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: nil), atMs: 0)

        let retry1 = machine.handle(.webSocketDisconnected(closeCode: 1006, isUnauthorized: false), atMs: 1_000)
        #expect(machine.backgroundConnectAttempts == 1)
        #expect(machine.phase == .connecting)
        #expect(retry1 == [
            .cancelTimer(kind: .connectTimeout),
            .connectWebSocket(wakeId: "w1"),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 16_000),
        ])

        let retry2 = machine.handle(.webSocketDisconnected(closeCode: 1006, isUnauthorized: false), atMs: 2_000)
        #expect(machine.backgroundConnectAttempts == 2)
        #expect(retry2 == [
            .cancelTimer(kind: .connectTimeout),
            .connectWebSocket(wakeId: "w1"),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 17_000),
        ])

        let exhausted = machine.handle(.webSocketDisconnected(closeCode: 1006, isUnauthorized: false), atMs: 3_000)
        #expect(machine.phase == .sleeping)
        #expect(machine.backgroundDeadlineMs == nil)
        #expect(exhausted == [
            .cancelTimer(kind: .connectTimeout),
            .cancelTimer(kind: .backgroundBudget),
            .finishBackgroundWake(wakeId: "w1", outcome: .failed),
        ])
    }

    @Test func backgroundConnectTimeoutRetriesOrFailsWhenBudgetExhausted() {
        var machine = PushWakeMachine(
            config: PushWakeConfig(connectTimeoutMs: 12_000, maxBackgroundConnectAttempts: 1)
        )
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 25_000), atMs: 0)

        let retry = machine.handle(.timerFired(.connectTimeout), atMs: 12_000)
        #expect(machine.phase == .connecting)
        #expect(machine.backgroundConnectAttempts == 1)
        #expect(retry == [
            .closeWebSocket(code: 1000, reason: "idle"),
            .connectWebSocket(wakeId: "w1"),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 24_000),
        ])

        let failed = machine.handle(.timerFired(.connectTimeout), atMs: 24_000)
        #expect(machine.phase == .sleeping)
        #expect(failed == [
            .cancelTimer(kind: .backgroundBudget),
            .closeWebSocket(code: 1000, reason: "background-budget"),
            .finishBackgroundWake(wakeId: "w1", outcome: .failed),
        ])
    }

    @Test func ownerPauseResumeAndEnrolmentChangedTransitionCleanly() {
        var machine = PushWakeMachine(isForeground: true)
        _ = machine.handle(.foregroundEntered, atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 500)

        let pausing = machine.handle(.ownerPaused, atMs: 1_000)
        #expect(machine.phase == .closing)
        #expect(pausing == [.closeWebSocket(code: 1000, reason: "paused")])

        let paused = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 1_100)
        #expect(machine.phase == .paused)
        #expect(paused == [])

        let resumed = machine.handle(.ownerResumed, atMs: 2_000)
        #expect(machine.phase == .connecting)
        #expect(resumed == [
            .connectWebSocket(wakeId: nil),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 17_000),
        ])

        let unenrolling = machine.handle(.enrolmentChanged(isEnrolled: false), atMs: 3_000)
        #expect(machine.phase == .closing)
        #expect(!machine.isEnrolled)
        #expect(unenrolling == [
            .cancelTimer(kind: .connectTimeout),
            .closeWebSocket(code: 1000, reason: "idle"),
        ])

        let retired = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 3_100)
        #expect(machine.phase == .retired)
        #expect(retired == [.forgetEnrolment])

        let reenrolled = machine.handle(.enrolmentChanged(isEnrolled: true), atMs: 4_000)
        #expect(machine.isEnrolled)
        #expect(machine.phase == .connecting)
        #expect(reenrolled == [
            .connectWebSocket(wakeId: nil),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 19_000),
        ])
    }

    @Test func closingStatePreservesBudgetExpiryBackgroundTransitionAndReenrolment() {
        var budgetExpiringWhileReconnecting = PushWakeMachine()
        _ = budgetExpiringWhileReconnecting.handle(
            .pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 25_000),
            atMs: 0
        )
        _ = budgetExpiringWhileReconnecting.handle(.webSocketConnected, atMs: 500)
        _ = budgetExpiringWhileReconnecting.handle(.timerFired(.idleTimeout), atMs: 5_500)
        _ = budgetExpiringWhileReconnecting.handle(
            .pushReceived(PushWakeSignal(wakeId: "w2", kind: .alert), budgetMs: 25_000),
            atMs: 5_600
        )
        #expect(budgetExpiringWhileReconnecting.closeTarget == .reconnecting)

        let expired = budgetExpiringWhileReconnecting.handle(.backgroundBudgetExpiring, atMs: 6_000)
        #expect(expired == [.cancelTimer(kind: .backgroundBudget)])
        #expect(budgetExpiringWhileReconnecting.closeTarget == .sleeping)
        #expect(budgetExpiringWhileReconnecting.backgroundDeadlineMs == nil)

        let closedAfterExpiry = budgetExpiringWhileReconnecting.handle(
            .webSocketDisconnected(closeCode: 1000, isUnauthorized: false),
            atMs: 6_100
        )
        #expect(budgetExpiringWhileReconnecting.phase == .sleeping)
        #expect(closedAfterExpiry == [
            .finishBackgroundWake(wakeId: "w1", outcome: .idle),
            .finishBackgroundWake(wakeId: "w2", outcome: .idle),
        ])

        var pausedWhileClosing = PushWakeMachine(isForeground: true)
        _ = pausedWhileClosing.handle(.foregroundEntered, atMs: 0)
        _ = pausedWhileClosing.handle(.webSocketConnected, atMs: 500)
        _ = pausedWhileClosing.handle(.ownerPaused, atMs: 1_000)
        let bgWhilePausedClose = pausedWhileClosing.handle(.backgroundEntered(budgetMs: 2_000), atMs: 1_100)
        #expect(bgWhilePausedClose == [])
        #expect(pausedWhileClosing.closeTarget == .paused)
        _ = pausedWhileClosing.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 1_200)
        #expect(pausedWhileClosing.phase == .paused)

        var fgReconnectingClose = PushWakeMachine(isForeground: true)
        _ = fgReconnectingClose.handle(.foregroundEntered, atMs: 0)
        _ = fgReconnectingClose.handle(.webSocketConnected, atMs: 500)
        _ = fgReconnectingClose.handle(.networkSignal(isReconnect: true), atMs: 1_000)
        #expect(fgReconnectingClose.closeTarget == .reconnecting)
        let bgZeroOnReconnectClose = fgReconnectingClose.handle(.backgroundEntered(budgetMs: 2_000), atMs: 1_100)
        #expect(bgZeroOnReconnectClose == [])
        #expect(fgReconnectingClose.closeTarget == .sleeping)
        _ = fgReconnectingClose.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 1_200)
        #expect(fgReconnectingClose.phase == .sleeping)

        var reenrolledDuringClose = PushWakeMachine(isForeground: true)
        _ = reenrolledDuringClose.handle(.foregroundEntered, atMs: 0)
        _ = reenrolledDuringClose.handle(.webSocketConnected, atMs: 500)
        _ = reenrolledDuringClose.handle(.enrolmentChanged(isEnrolled: false), atMs: 1_000)
        #expect(reenrolledDuringClose.closeTarget == .retired)
        let reenrolledEarly = reenrolledDuringClose.handle(.enrolmentChanged(isEnrolled: true), atMs: 1_100)
        #expect(reenrolledEarly == [])
        #expect(reenrolledDuringClose.isEnrolled)
        #expect(reenrolledDuringClose.closeTarget == .reconnecting)
        let reconnectAfterClose = reenrolledDuringClose.handle(
            .webSocketDisconnected(closeCode: 1000, isUnauthorized: false),
            atMs: 1_200
        )
        #expect(reenrolledDuringClose.phase == .connecting)
        #expect(reenrolledDuringClose.isEnrolled)
        #expect(reconnectAfterClose == [
            .connectWebSocket(wakeId: nil),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 16_200),
        ])
    }
}
