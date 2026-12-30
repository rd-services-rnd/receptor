import Foundation
import Synchronization
import Testing
@testable import ReceptorCore

@Suite struct PushWakeRetryTests {
    private static let lost = PushWakeEvent.webSocketDisconnected(closeCode: nil, isUnauthorized: false)
    private static let failed = PushWakeAction.finishBackgroundWake(wakeId: "w1", outcome: .failed)

    private func buildWoken(
        kind: PushWakeOpenWireNames.ProvisionalWakeKind = .activity,
        deadlineMs: Int64? = nil
    ) -> PushWakeMachine {
        var machine = PushWakeMachine()
        let signal = PushWakeSignal(wakeId: "w1", kind: kind, deadlineMs: deadlineMs)
        _ = machine.handle(.pushReceived(signal, budgetMs: 25_000), atMs: 0)
        return machine
    }

    private func findRetryAtMs(_ actions: [PushWakeAction]) -> Int64? {
        actions.compactMap { action in
            guard case .scheduleTimer(.reconnectBackoff, let deadlineMs) = action else { return nil }
            return deadlineMs
        }.last
    }

    private func failUntilTheEnd(_ machine: inout PushWakeMachine) throws -> (triesAtMs: [Int64], endedAtMs: Int64, last: [PushWakeAction]) {
        var triesAtMs: [Int64] = [0]
        for _ in 0..<100 {
            let retryAtMs = try #require(findRetryAtMs(machine.handle(Self.lost, atMs: triesAtMs.last ?? 0)))
            let budgetEndMs = try #require(machine.backgroundDeadlineMs)
            if budgetEndMs <= retryAtMs {
                return (triesAtMs, budgetEndMs, machine.handle(.timerFired(.backgroundBudget), atMs: budgetEndMs))
            }
            let actions = machine.handle(.timerFired(.reconnectBackoff), atMs: retryAtMs)
            guard machine.phase == .connecting else { return (triesAtMs, retryAtMs, actions) }
            triesAtMs.append(retryAtMs)
        }
        throw CancellationError()
    }

    @Test(arguments: PushWakeOpenWireNames.ProvisionalWakeKind.allCases)
    func aWakeKeepsTryingWithShortWaitsAndThenAnswers(kind: PushWakeOpenWireNames.ProvisionalWakeKind) {
        var machine = buildWoken(kind: kind)
        var nowMs: Int64 = 100
        for waitMs: Int64 in [500, 1_000, 2_000, 2_000] {
            let waiting = machine.handle(Self.lost, atMs: nowMs)
            #expect(machine.phase == .retrying)
            #expect(waiting == [
                .cancelTimer(kind: .connectTimeout), .scheduleTimer(kind: .reconnectBackoff, deadlineMs: nowMs + waitMs)
            ])
            nowMs += waitMs
            let trying = machine.handle(.timerFired(.reconnectBackoff), atMs: nowMs)
            #expect(trying.first == .connectWebSocket(wakeId: "w1"))
        }
        #expect(machine.connectTries == 5)
        #expect(machine.handle(.webSocketConnected, atMs: nowMs) == [.cancelTimer(kind: .connectTimeout)])
        #expect(machine.phase == .serving)
        #expect(machine.handle(.requestStarted(id: "r1"), atMs: nowMs) == [])
        #expect(machine.backgroundDeadlineMs == 22_000)
    }

    @Test func aStartStopsTryingAtItsDeadline() throws {
        var machine = buildWoken(deadlineMs: 6_000)
        let run = try failUntilTheEnd(&machine)
        #expect(run.triesAtMs == [0, 500, 1_500, 3_500, 5_500])
        #expect(run.endedAtMs == 6_000)
        #expect(run.last.contains(Self.failed))
        #expect(machine.phase == .sleeping)
    }

    @Test func aWakeStopsTryingWhenTheTimeFromIosIsNearlyOver() throws {
        var machine = buildWoken(deadlineMs: 90_000)
        let run = try failUntilTheEnd(&machine)
        #expect(run.triesAtMs.last == 21_500)
        #expect(run.endedAtMs == 22_000)
        #expect(run.last.contains(Self.failed))
        #expect(machine.phase == .sleeping)
    }

    @Test func aTryThatHangsIsLeftAndTriedAgain() {
        var machine = buildWoken(kind: .background)
        let hung = machine.handle(.timerFired(.connectTimeout), atMs: 15_000)
        #expect(hung == [
            .closeWebSocket(code: 1000, reason: PushWakeOpenWireNames.ProvisionalCloseReason.idle),
            .scheduleTimer(kind: .reconnectBackoff, deadlineMs: 15_500)
        ])
        #expect(machine.handle(.webSocketDisconnected(closeCode: nil, isUnauthorized: false), atMs: 15_100) == [])
        #expect(machine.phase == .retrying)
    }

    @Test func aTryThatHangsIsLeftAtTheStartsDeadline() {
        var machine = PushWakeMachine()
        let signal = PushWakeSignal(wakeId: "w1", kind: .activity, deadlineMs: 9_000)
        let started = machine.handle(.pushReceived(signal, budgetMs: 25_000), atMs: 0)
        #expect(started.contains(.scheduleTimer(kind: .connectTimeout, deadlineMs: 9_000)))
        #expect(machine.handle(.timerFired(.connectTimeout), atMs: 9_000).contains(Self.failed))
        #expect(machine.phase == .sleeping)
    }

    @Test func aRefusedSignInIsNeverTriedAgain() {
        var machine = buildWoken()
        let refused = machine.handle(.signInRefused, atMs: 100)
        #expect(refused.contains(Self.failed))
        #expect(findRetryAtMs(refused) == nil)
        #expect(machine.phase == .sleeping)
        #expect(machine.handle(.networkSignal(isReconnect: false), atMs: 200) == [])

        var removed = buildWoken()
        let actions = removed.handle(.webSocketDisconnected(closeCode: nil, isUnauthorized: true), atMs: 100)
        #expect(actions.contains(.finishBackgroundWake(wakeId: "w1", outcome: .retired)))
        #expect(removed.phase == .retired)
        #expect(removed.handle(.networkSignal(isReconnect: false), atMs: 200) == [])
    }

    @Test(arguments: [false, true])
    func theNetworkComingBackEndsTheWaitAtOnce(isReconnect: Bool) {
        var machine = buildWoken()
        for nowMs: Int64 in [100, 1_000, 3_000] {
            _ = machine.handle(Self.lost, atMs: nowMs)
            if nowMs < 3_000 { _ = machine.handle(.timerFired(.reconnectBackoff), atMs: nowMs + 900) }
        }
        let back = machine.handle(.networkSignal(isReconnect: isReconnect), atMs: 3_200)
        #expect(back == [
            .cancelTimer(kind: .reconnectBackoff), .connectWebSocket(wakeId: "w1"),
            .scheduleTimer(kind: .connectTimeout, deadlineMs: 18_200)
        ])
        #expect(findRetryAtMs(machine.handle(Self.lost, atMs: 3_300)) == 3_800)
    }

    @Test func aSecondPushWhileWaitingTriesAtOnceAndKeepsTheLaterDeadline() throws {
        var machine = buildWoken(deadlineMs: 4_000)
        _ = machine.handle(Self.lost, atMs: 100)
        let second = PushWakeSignal(wakeId: "w2", kind: .activity, deadlineMs: 9_000)
        let actions = machine.handle(.pushReceived(second, budgetMs: 25_000), atMs: 200)
        #expect(actions.contains(.connectWebSocket(wakeId: "w2")))
        #expect(machine.connectDeadlineMs == 9_000)
        #expect(machine.pendingWakeIds == ["w1", "w2"])
    }

    @Test func pausingRemovingOrOpeningTheAppEndsTheWait() {
        var paused = buildWoken()
        _ = paused.handle(Self.lost, atMs: 100)
        #expect(paused.handle(.ownerPaused, atMs: 200).contains(.finishBackgroundWake(wakeId: "w1", outcome: .paused)))
        #expect(paused.handle(.timerFired(.reconnectBackoff), atMs: 600) == [])

        var removed = buildWoken()
        _ = removed.handle(Self.lost, atMs: 100)
        #expect(removed.handle(.enrolmentChanged(isEnrolled: false), atMs: 200).contains(.forgetEnrolment))
        #expect(removed.phase == .retired)

        var opened = buildWoken()
        _ = opened.handle(Self.lost, atMs: 100)
        #expect(opened.handle(.foregroundEntered, atMs: 200).contains(.connectWebSocket(wakeId: nil)))
        #expect(opened.phase == .connecting)
    }

    private func buildDriver(deadlineMs: Int64) async -> (PushWakeDriver, ManualClock, ConnectionEventList) {
        let clock = ManualClock(nowMs: 0)
        let events = ConnectionEventList()
        let driver = PushWakeDriver(
            machine: PushWakeMachine(), link: RecordingWakePort(), clock: clock, sleeper: ManualSleeper(),
            recordFailure: { _ in }, recordConnection: events.add, onReport: { _ in }
        )
        let signal = PushWakeSignal(wakeId: "w1", kind: .activity, deadlineMs: deadlineMs)
        await driver.handleReceivedPush(signal, budgetMs: 25_000, receivedAt: .now)
        return (driver, clock, events)
    }

    @Test func diagnosticsSayHowManyTriesAConnectionTook() async throws {
        let (driver, _, events) = await buildDriver(deadlineMs: 20_000)
        await driver.handle(Self.lost)
        await driver.handle(.networkSignal(isReconnect: false))
        await driver.handle(.webSocketConnected)
        try #require(events.all.count == 1)
        guard case .wakeChanged(.connected, let afterMs, 2, nil) = events.all[0] else {
            Issue.record("Missing the number of tries")
            return
        }
        #expect(afterMs >= 0)
    }

    @Test(arguments: [true, false])
    func diagnosticsSayHowManyTriesFailed(isRefused: Bool) async throws {
        let (driver, clock, events) = await buildDriver(deadlineMs: 4_000)
        await driver.handle(Self.lost)
        await driver.handle(.networkSignal(isReconnect: false))
        if isRefused {
            await driver.handle(.signInRefused)
        } else {
            clock.set(4_000)
            await driver.handle(Self.lost)
        }
        try #require(events.all.count == 1)
        guard case .wakeChanged(.notConnected, _, 2, nil) = events.all[0] else {
            Issue.record("Missing the number of tries")
            return
        }
    }

    @Test func diagnosticsKeepTheTriesWhenTheTimeFromIosRunsOut() async throws {
        let (driver, _, events) = await buildDriver(deadlineMs: 90_000)
        await driver.handle(Self.lost)
        await driver.handle(.backgroundBudgetExpiring)
        try #require(events.all.count == 1)
        guard case .wakeChanged(.backgroundTimeEnded, _, 1, nil) = events.all[0] else {
            Issue.record("Missing the number of tries")
            return
        }
    }
}

final class ConnectionEventList: Sendable {
    private let events = Mutex<[ConnectionEvent.Kind]>([])
    func add(_ event: ConnectionEvent.Kind) { events.withLock { $0.append(event) } }
    var all: [ConnectionEvent.Kind] { events.withLock { $0 } }
}
