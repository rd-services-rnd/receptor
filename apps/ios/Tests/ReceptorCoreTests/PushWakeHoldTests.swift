import Foundation
import Testing
@testable import ReceptorCore

@Suite struct PushWakeHoldTests {
    private func buildConnected() -> PushWakeMachine {
        var machine = PushWakeMachine()
        _ = machine.handle(.foregroundEntered, atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 500)
        return machine
    }

    @Test func aHeldConnectionStaysUntilThreeSecondsBeforeTheEnd() {
        var machine = buildConnected()

        let leaving = machine.handle(.backgroundEntered(budgetMs: 29_500), atMs: 1_000)

        #expect(leaving == [.scheduleTimer(kind: .backgroundBudget, deadlineMs: 27_500)])
        #expect(machine.phase == .serving)
        let ending = machine.handle(.timerFired(.backgroundBudget), atMs: 27_500)
        #expect(ending == [.closeWebSocket(code: 1000, reason: PushWakeOpenWireNames.ProvisionalCloseReason.backgroundBudget)])
    }

    @Test func aHeldConnectionAnswersAndGoesOnWaiting() {
        var machine = buildConnected()
        _ = machine.handle(.backgroundEntered(budgetMs: 29_500), atMs: 1_000)

        for (id, startMs) in [("r1", Int64(8_000)), ("r2", 20_000)] {
            #expect(machine.handle(.requestStarted(id: id), atMs: startMs) == [])
            #expect(machine.handle(.requestFinished(id: id), atMs: startMs + 1_000) == [])
        }

        #expect(machine.phase == .serving)
        #expect(machine.servedRequestsInSession == 2)
    }

    @Test func aHeldConnectionThatDropsComesBackWhileTimeRemains() {
        var machine = buildConnected()
        _ = machine.handle(.backgroundEntered(budgetMs: 29_500), atMs: 1_000)

        let dropped = machine.handle(.webSocketDisconnected(closeCode: 1006, isUnauthorized: false), atMs: 5_000)
        _ = machine.handle(.webSocketConnected, atMs: 6_000)

        #expect(dropped.contains(.connectWebSocket(wakeId: nil)))
        #expect(machine.handle(.requestStarted(id: "r1"), atMs: 20_000) == [])
        #expect(machine.phase == .serving)
    }

    @Test func comingBackAndLeavingAgainStartsANewHold() {
        var machine = buildConnected()
        _ = machine.handle(.backgroundEntered(budgetMs: 29_500), atMs: 1_000)
        _ = machine.handle(.foregroundEntered, atMs: 4_000)

        let leaving = machine.handle(.backgroundEntered(budgetMs: 25_000), atMs: 5_000)

        #expect(leaving == [.scheduleTimer(kind: .backgroundBudget, deadlineMs: 27_000)])
    }

    @Test func aPushThatArrivesAsAHoldClosesKeepsTheUsualShortWait() {
        var machine = buildConnected()
        _ = machine.handle(.backgroundEntered(budgetMs: 29_500), atMs: 1_000)
        _ = machine.handle(.timerFired(.backgroundBudget), atMs: 27_500)

        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 25_000), atMs: 27_550)
        _ = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 27_600)
        let connected = machine.handle(.webSocketConnected, atMs: 28_000)

        #expect(connected.contains(.scheduleTimer(kind: .idleTimeout, deadlineMs: 33_000)))
    }

    @Test func linkingInTheBackgroundIsNotAHold() {
        var machine = PushWakeMachine()
        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 25_000), atMs: 0)
        _ = machine.handle(.webSocketConnected, atMs: 500)

        let actions = machine.handle(.backgroundEntered(budgetMs: 25_000), atMs: 1_000)

        #expect(!machine.isHeld)
        #expect(actions.contains(.scheduleTimer(kind: .idleTimeout, deadlineMs: 6_000)))
    }

    @Test func aPushAfterAHoldKeepsTheUsualShortWait() {
        var machine = buildConnected()
        _ = machine.handle(.backgroundEntered(budgetMs: 29_500), atMs: 1_000)
        _ = machine.handle(.timerFired(.backgroundBudget), atMs: 27_500)
        _ = machine.handle(.webSocketDisconnected(closeCode: 1000, isUnauthorized: false), atMs: 27_600)

        _ = machine.handle(.pushReceived(PushWakeSignal(wakeId: "w1", kind: .background), budgetMs: 25_000), atMs: 60_000)
        let connected = machine.handle(.webSocketConnected, atMs: 61_000)

        #expect(connected.contains(.scheduleTimer(kind: .idleTimeout, deadlineMs: 66_000)))
    }
}
