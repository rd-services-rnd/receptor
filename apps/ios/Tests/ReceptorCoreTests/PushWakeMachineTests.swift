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
        #expect(machine.handle(.requestFinished(id: "r"), atMs: 6_010).isEmpty)
        #expect(machine.phase == .serving)
    }

    @Test(arguments: [PushWakeOpenWireNames.ProvisionalWakeKind.alert, .background, .activity])
    func aCardStartAndAnotherPushForOneCallConnectAndFinishOnce(second: PushWakeOpenWireNames.ProvisionalWakeKind) {
        var machine = PushWakeMachine()
        let connects = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w", kind: .activity), budgetMs: nil), atMs: 0)
        #expect(connects.contains(.connectWebSocket(wakeId: "w")))
        let again = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w", kind: second), budgetMs: nil), atMs: 100)
        #expect(again == [.scheduleTimer(kind: .backgroundBudget, deadlineMs: 22_100)])
        _ = machine.handle(.webSocketConnected, atMs: 200)
        _ = machine.handle(.requestStarted(id: "r"), atMs: 300)
        _ = machine.handle(.requestFinished(id: "r"), atMs: 400)
        _ = machine.handle(.timerFired(.backgroundBudget), atMs: 22_100)
        let closed = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 22_200)
        #expect(closed.filter { $0 == .finishBackgroundWake(wakeId: "w", outcome: .served) }.count == 1)
    }

    @Test func backgroundPushWakesServesAndStaysUntilItsTimeEnds() {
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
        ])

        let startedActions = machine.handle(.requestStarted(id: "req-1"), atMs: 3_000)
        #expect(machine.activeRequestIds == ["req-1"])
        #expect(machine.servedRequestsInSession == 1)
        #expect(startedActions == [])

        let approvalActions = machine.handle(.approvalRequired(requestId: "req-1"), atMs: 3_500)
        #expect(machine.pendingApprovalRequestIds == ["req-1"])
        #expect(approvalActions == [.notifyOwnerForApproval(requestId: "req-1")])

        let dupApproval = machine.handle(.approvalRequired(requestId: "req-1"), atMs: 3_600)
        #expect(dupApproval == [])

        let finishedActions = machine.handle(.requestFinished(id: "req-1"), atMs: 5_000)
        #expect(machine.activeRequestIds.isEmpty)
        #expect(machine.pendingApprovalRequestIds.isEmpty)
        #expect(finishedActions == [])

        let endingActions = machine.handle(.timerFired(.backgroundBudget), atMs: 23_000)
        #expect(machine.phase == .closing)
        #expect(endingActions == [.closeWebSocket(code: 1000, reason: "background-budget")])

        let closedActions = machine.handle(
            .webSocketDisconnected(closeCode: 1000, isUnauthorized: false),
            atMs: 23_100
        )
        #expect(machine.phase == .sleeping)
        #expect(machine.pendingWakeIds.isEmpty)
        #expect(machine.backgroundDeadlineMs == nil)
        #expect(closedActions == [
            .finishBackgroundWake(wakeId: "w1", outcome: .served),
        ])
    }

    @Test func aWakeWithNoRequestsFinishesWithIdleOutcome() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 25_000), atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 500)
        _ = machine.handle(.timerFired(.backgroundBudget), atMs: 22_000)
        let actions = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 22_100)
        #expect(actions == [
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
        ])

        _ = machine.handle(.timerFired(.backgroundBudget), atMs: 31_000)
        #expect(machine.phase == .closing)

        let coalescedClosing = machine.handle(
            .pushReceived(PushWakeSignal(wakeId: "w4", kind: .alert), budgetMs: 25_000),
            atMs: 31_100
        )
        #expect(machine.pendingWakeIds == ["w1", "w2", "w3", "w4"])
        #expect(machine.closeTarget == .reconnecting)
        #expect(coalescedClosing == [.scheduleTimer(kind: .backgroundBudget, deadlineMs: 53_100)])

        let reconnected = machine.handle(
            .webSocketDisconnected(closeCode: 1000, isUnauthorized: false),
            atMs: 31_200
        )
        #expect(machine.phase == .connecting)
        #expect(reconnected == [
            .connectWebSocket(wakeId: "w4"),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 46_200),
        ])

        _ = machine.handle(.webSocketConnected, atMs: 32_000)
        _ = machine.handle(.requestStarted(id: "r1"), atMs: 32_500)
        _ = machine.handle(.requestFinished(id: "r1"), atMs: 33_000)
        _ = machine.handle(.timerFired(.backgroundBudget), atMs: 53_100)
        let finalActions = machine.handle(
            .webSocketDisconnected(closeCode: 1000, isUnauthorized: false),
            atMs: 53_200
        )
        #expect(machine.phase == .sleeping)
        #expect(finalActions == [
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
