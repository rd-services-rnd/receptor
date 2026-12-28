import Foundation
import Testing
@testable import ReceptorCore

@Suite struct PushWakeMachineTests {
    @Test func aRequestAheadOfTheOpenCallbackKeepsTheSocketBusy() {
        var machine = PushWakeMachine()
        let signal = PushWakeSignal(wakeId: "w", kind: .background)
        _ = machine.handle(.pushReceived(signal, budgetMs: nil), atMs: 0)
        _ = machine.handle(.requestStarted(id: "r"), atMs: 50)
        let opened = machine.handle(.webSocketConnected, atMs: 51)
        #expect(opened == [.cancelTimer(kind: .connectTimeout)])
        #expect(machine.handle(.timerFired(.idleTimeout), atMs: 6_000).isEmpty)
        #expect(machine.handle(.requestFinished(id: "r"), atMs: 6_010) == [
            .scheduleTimer(kind: .idleTimeout, deadlineMs: 16_010)
        ])
    }

    @Test func backgroundPushWakesServesAndClosesCleanlyOnIdle() {
        var machine = PushWakeMachine()
        let signal = PushWakeSignal(wakeId: "w1", kind: .background)

        let wakeActions = machine.handle(.pushReceived(signal, budgetMs: nil), atMs: 1_000)
        #expect(machine.phase == .connecting)
        #expect(machine.pendingWakeIds == ["w1"])
        #expect(machine.backgroundDeadlineMs == 23_000)
        #expect(wakeActions == [
            .connectWebSocket(wakeId: "w1"),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 16_000),
            .scheduleTimer(kind: .backgroundBudget, deadlineMs: 23_000),
        ])

        let connectedActions = machine.handle(.webSocketConnected, atMs: 2_000)
        #expect(machine.phase == .serving)
        #expect(connectedActions == [
            .cancelTimer(kind: .connectTimeout),
            .scheduleTimer(kind: .idleTimeout, deadlineMs: 7_000),
        ])

        let startedActions = machine.handle(.requestStarted(id: "req-1"), atMs: 3_000)
        #expect(machine.activeRequestIds == ["req-1"])
        #expect(machine.servedRequestsInSession == 1)
        #expect(startedActions == [.cancelTimer(kind: .idleTimeout)])

        let approvalActions = machine.handle(.approvalRequired(requestId: "req-1"), atMs: 3_500)
        #expect(machine.pendingApprovalRequestIds == ["req-1"])
        #expect(approvalActions == [.notifyOwnerForApproval(requestId: "req-1")])

        let dupApproval = machine.handle(.approvalRequired(requestId: "req-1"), atMs: 3_600)
        #expect(dupApproval == [])

        let finishedActions = machine.handle(.requestFinished(id: "req-1"), atMs: 5_000)
        #expect(machine.activeRequestIds.isEmpty)
        #expect(machine.pendingApprovalRequestIds.isEmpty)
        #expect(finishedActions == [.scheduleTimer(kind: .idleTimeout, deadlineMs: 15_000)])

        let idleActions = machine.handle(.timerFired(.idleTimeout), atMs: 15_000)
        #expect(machine.phase == .closing)
        #expect(idleActions == [.closeWebSocket(code: 1000, reason: "idle")])

        let closedActions = machine.handle(
            .webSocketDisconnected(closeCode: 1000, isUnauthorized: false),
            atMs: 15_100
        )
        #expect(machine.phase == .sleeping)
        #expect(machine.pendingWakeIds.isEmpty)
        #expect(machine.backgroundDeadlineMs == nil)
        #expect(closedActions == [
            .cancelTimer(kind: .backgroundBudget),
            .finishBackgroundWake(wakeId: "w1", outcome: .served),
        ])
    }

    @Test func backgroundIdleWithoutRequestsFinishesWithIdleOutcome() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 25_000), atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 500)
        _ = machine.handle(.timerFired(.idleTimeout), atMs: 5_500)
        let actions = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 5_600)
        #expect(actions == [
            .cancelTimer(kind: .backgroundBudget),
            .finishBackgroundWake(wakeId: "w1", outcome: .idle),
        ])
    }

    @Test func rejectsPushImmediatelyWhenUnenrolledPausedRetiredOrNoBudget() {
        var unenrolled = PushWakeMachine(isEnrolled: false)
        #expect(
            unenrolled.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: nil), atMs: 0)
                == [.finishBackgroundWake(wakeId: "w1", outcome: .noData)]
        )
        #expect(unenrolled.phase == .sleeping)

        var paused = PushWakeMachine(phase: .paused)
        #expect(
            paused.handle(.pushReceived(PushWakeSignal(wakeId: "w2", kind: .alert), budgetMs: nil), atMs: 0)
                == [.finishBackgroundWake(wakeId: "w2", outcome: .paused)]
        )
        #expect(paused.phase == .paused)

        var retired = PushWakeMachine(phase: .retired, isEnrolled: false)
        #expect(
            retired.handle(.pushReceived(PushWakeSignal(wakeId: "w3", kind: .background), budgetMs: nil), atMs: 0)
                == [.finishBackgroundWake(wakeId: "w3", outcome: .retired)]
        )
        #expect(retired.phase == .retired)

        var lowBudget = PushWakeMachine()
        #expect(
            lowBudget.handle(.pushReceived(PushWakeSignal(wakeId: "w4", kind: .background), budgetMs: 3_000), atMs: 1_000)
                == [.finishBackgroundWake(wakeId: "w4", outcome: .failed)]
        )
        #expect(lowBudget.phase == .sleeping)
    }

    @Test func coalescesPushesAcrossConnectingServingAndClosing() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 20_000), atMs: 0)
        let coalescedConnecting = machine.handle(
            .pushReceived(PushWakeSignal(wakeId: "w2", kind: .alert), budgetMs: 28_000),
            atMs: 1_000
        )
        #expect(machine.pendingWakeIds == ["w1", "w2"])
        #expect(machine.backgroundDeadlineMs == 26_000)
        #expect(coalescedConnecting == [.scheduleTimer(kind: .backgroundBudget, deadlineMs: 26_000)])

        _ = machine.handle(.webSocketConnected, atMs: 2_000)
        let coalescedServing = machine.handle(
            .pushReceived(PushWakeSignal(wakeId: "w3", kind: .background), budgetMs: 30_000),
            atMs: 4_000
        )
        #expect(machine.pendingWakeIds == ["w1", "w2", "w3"])
        #expect(machine.backgroundDeadlineMs == 31_000)
        #expect(coalescedServing == [
            .scheduleTimer(kind: .backgroundBudget, deadlineMs: 31_000),
            .scheduleTimer(kind: .idleTimeout, deadlineMs: 9_000),
        ])

        _ = machine.handle(.timerFired(.idleTimeout), atMs: 9_000)
        #expect(machine.phase == .closing)

        let coalescedClosing = machine.handle(
            .pushReceived(PushWakeSignal(wakeId: "w4", kind: .alert), budgetMs: 25_000),
            atMs: 9_100
        )
        #expect(machine.pendingWakeIds == ["w1", "w2", "w3", "w4"])
        #expect(machine.closeTarget == .reconnecting)
        #expect(coalescedClosing == [.scheduleTimer(kind: .backgroundBudget, deadlineMs: 31_100)])

        let reconnected = machine.handle(
            .webSocketDisconnected(closeCode: 1000, isUnauthorized: false),
            atMs: 9_200
        )
        #expect(machine.phase == .connecting)
        #expect(reconnected == [
            .connectWebSocket(wakeId: "w4"),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 24_200),
        ])

        _ = machine.handle(.webSocketConnected, atMs: 10_000)
        _ = machine.handle(.requestStarted(id: "r1"), atMs: 10_500)
        _ = machine.handle(.requestFinished(id: "r1"), atMs: 11_000)
        _ = machine.handle(.timerFired(.idleTimeout), atMs: 21_000)
        let finalActions = machine.handle(
            .webSocketDisconnected(closeCode: 1000, isUnauthorized: false),
            atMs: 21_100
        )
        #expect(machine.phase == .sleeping)
        #expect(finalActions == [
            .cancelTimer(kind: .backgroundBudget),
            .finishBackgroundWake(wakeId: "w1", outcome: .served),
            .finishBackgroundWake(wakeId: "w2", outcome: .served),
            .finishBackgroundWake(wakeId: "w3", outcome: .served),
            .finishBackgroundWake(wakeId: "w4", outcome: .served),
        ])
    }

    @Test func backgroundBudgetExpirationCancelsActiveRequestsAndClosesCleanly() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 10_000), atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 1_000)
        _ = machine.handle(.requestStarted(id: "r1"), atMs: 2_000)

        let expiring = machine.handle(.timerFired(.backgroundBudget), atMs: 7_000)
        #expect(machine.phase == .closing)
        #expect(machine.activeRequestIds.isEmpty)
        #expect(expiring == [
            .cancelActiveRequests,
            .closeWebSocket(code: 1000, reason: "background-budget"),
        ])

        let finished = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 7_100)
        #expect(machine.phase == .sleeping)
        #expect(finished == [.finishBackgroundWake(wakeId: "w1", outcome: .served)])
    }

    @Test func backgroundBudgetExpiringSignalAlsoClosesConnectingSession() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 10_000), atMs: 0)
        let actions = machine.handle(.backgroundBudgetExpiring, atMs: 6_500)
        #expect(machine.phase == .closing)
        #expect(actions == [
            .cancelTimer(kind: .backgroundBudget),
            .cancelTimer(kind: .connectTimeout),
            .closeWebSocket(code: 1000, reason: "background-budget"),
        ])
        let closed = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 6_600)
        #expect(closed == [.finishBackgroundWake(wakeId: "w1", outcome: .idle)])
    }

    @Test func requestFinishedPastBudgetCutoffClosesImmediately() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 10_000), atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 1_000)
        _ = machine.handle(.requestStarted(id: "r1"), atMs: 2_000)
        let actions = machine.handle(.requestFinished(id: "r1"), atMs: 7_500)
        #expect(machine.phase == .closing)
        #expect(actions == [.closeWebSocket(code: 1000, reason: "background-budget")])
    }
}
