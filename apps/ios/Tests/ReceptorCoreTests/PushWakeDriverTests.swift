import Foundation
import Testing
@testable import ReceptorCore

@Suite("Push wake driver")
struct PushWakeDriverTests {
    private static let wakeOne = PushWakeSignal(wakeId: "wake-1", kind: .background)
    private static let wakeTwo = PushWakeSignal(wakeId: "wake-2", kind: .background)

    private struct Rig {
        let driver: PushWakeDriver
        let port: RecordingWakePort
        let clock: ManualClock
        let sleeper: ManualSleeper
        let reports: ReportList
        let failures: TestFailureList
    }

    private func makeRig(
        machine: PushWakeMachine = PushWakeMachine(),
        sleeper: ManualSleeper = ManualSleeper(),
        hasReportListener: Bool = true
    ) -> Rig {
        let port = RecordingWakePort()
        let clock = ManualClock(nowMs: 1_000)
        let reports = ReportList()
        let failures = TestFailureList()
        let listener: @Sendable (PushWakeReport) async -> Void = { reports.add($0) }
        let driver = PushWakeDriver(
            machine: machine,
            link: port,
            clock: clock,
            sleeper: sleeper,
            recordFailure: { failures.add($0) },
            onReport: hasReportListener ? listener : nil
        )
        return Rig(driver: driver, port: port, clock: clock, sleeper: sleeper, reports: reports, failures: failures)
    }

    private func requireSleepIndex(_ rig: Rig, durationMs: Int64) async throws -> Int {
        try #require(await rig.sleeper.durations.lastIndex(of: durationMs))
    }

    @Test func alertForTheSameWakeExtendsTheDeadlineWithoutReconnecting() async throws {
        let rig = makeRig()
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 25_000))
        await rig.sleeper.waitForSleeps(2)
        let first = try await requireSleepIndex(rig, durationMs: 22_000)
        rig.clock.set(5_000)
        let alert = PushWakeSignal(wakeId: Self.wakeOne.wakeId, kind: .alert)
        await rig.driver.handle(.pushReceived(alert, budgetMs: 25_000))
        await rig.sleeper.waitForSleeps(3)
        await rig.sleeper.waitForCancel(of: first)
        #expect(await rig.sleeper.durations.last == 22_000)
        #expect(await rig.port.calls == [.connect(wakeId: "wake-1")])
        await rig.driver.handle(.ownerPaused)
    }

    @Test(arguments: [PushWakeOutcome.paused, .retired, .failed, .idle])
    func overlappingWakesFinishOncePerId(outcome: PushWakeOutcome) async {
        let rig = makeRig()
        for signal in [Self.wakeOne, Self.wakeTwo, Self.wakeOne] {
            await rig.driver.handle(.pushReceived(signal, budgetMs: 25_000))
        }
        switch outcome {
        case .paused: await rig.driver.handle(.ownerPaused)
        case .retired: await rig.driver.handle(.enrolmentChanged(isEnrolled: false))
        case .failed: await rig.driver.handle(.signInRefused)
        default: await rig.driver.handle(.backgroundBudgetExpiring)
        }
        if outcome != .failed { #expect(rig.reports.items.isEmpty) }
        await rig.driver.handle(linkState: .off)
        await rig.driver.handle(linkState: .off)
        #expect(rig.reports.items.suffix(2) == [
            .wakeFinished(wakeId: "wake-1", outcome: outcome),
            .wakeFinished(wakeId: "wake-2", outcome: outcome)
        ])
        #expect(rig.reports.items.count == (outcome == .retired ? 3 : 2))
    }

    @Test func lateExpiryCannotCloseTheForegroundSocket() async {
        let rig = makeRig()
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 25_000))
        await rig.driver.handle(.webSocketConnected)
        await rig.driver.handle(.foregroundEntered)
        await rig.driver.handle(.backgroundBudgetExpiring)
        #expect(await rig.driver.phase == .serving)
        #expect(rig.reports.items == [.wakeFinished(wakeId: "wake-1", outcome: .idle)])
        #expect(await rig.port.calls == [.connect(wakeId: "wake-1")])
    }

    @Test("A background wake connects, serves a request, stays until its time ends and reports served")
    func fullBackgroundWake() async throws {
        let rig = makeRig()
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        #expect(await rig.port.calls == [.connect(wakeId: "wake-1")])
        #expect(await rig.driver.phase == .connecting)
        await rig.sleeper.waitForSleeps(2)
        #expect(await Set(rig.sleeper.durations) == [15_000, 27_000])

        rig.clock.set(2_000)
        await rig.driver.handle(linkState: .connecting)
        await rig.driver.handle(linkState: .asleep(host: "h.example.test", isLinked: true))
        #expect(await rig.driver.phase == .serving)
        let connectTimeout = try await requireSleepIndex(rig, durationMs: 15_000)
        await rig.sleeper.waitForCancel(of: connectTimeout)

        rig.clock.set(2_500)
        await rig.driver.handle(.requestStarted(id: "r1"))
        rig.clock.set(3_000)
        await rig.driver.handle(.requestFinished(id: "r1"))
        #expect(await rig.sleeper.durations.count == 2)

        rig.clock.set(28_000)
        await rig.sleeper.wake(try await requireSleepIndex(rig, durationMs: 27_000))
        await rig.port.waitForCalls(2)
        #expect(await rig.driver.phase == .closing)

        await rig.driver.handle(linkState: .off)
        #expect(await rig.driver.phase == .sleeping)
        #expect(await rig.port.calls == [.connect(wakeId: "wake-1"), .close(code: 1000, reason: "background-budget")])
        #expect(rig.reports.items == [.wakeServed(wakeId: "wake-1"), .wakeFinished(wakeId: "wake-1", outcome: .served)])
        #expect(rig.failures.items.isEmpty)
    }

    @Test func aWakeIsReportedServedWhenItsFirstRequestArrives() async {
        let rig = makeRig()
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 25_000))
        await rig.driver.handle(.webSocketConnected)
        #expect(rig.reports.items.isEmpty)
        await rig.driver.handle(.requestStarted(id: "r1"))
        #expect(rig.reports.items == [.wakeServed(wakeId: "wake-1")])
        await rig.driver.handle(.ownerPaused)
    }

    @Test func anAlertThatArrivesAfterTheFirstRequestIsReportedServed() async {
        let rig = makeRig()
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 25_000))
        await rig.driver.handle(.webSocketConnected)
        await rig.driver.handle(.requestStarted(id: "r1"))
        await rig.driver.handle(.requestFinished(id: "r1"))
        await rig.driver.handle(.pushReceived(PushWakeSignal(wakeId: "wake-1", kind: .alert), budgetMs: 25_000))
        #expect(rig.reports.items == [.wakeServed(wakeId: "wake-1"), .wakeServed(wakeId: "wake-1")])
        await rig.driver.handle(.ownerPaused)
    }

    @Test func aRequestThatOvertakesTheConnectionIsReportedServedOnceConnected() async {
        let rig = makeRig()
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 25_000))
        await rig.driver.handle(.requestStarted(id: "r1"))
        #expect(rig.reports.items.isEmpty)
        await rig.driver.handle(.webSocketConnected)
        #expect(rig.reports.items == [.wakeServed(wakeId: "wake-1")])
        await rig.driver.handle(.ownerPaused)
    }

    @Test("Actions run in the order the machine returns them")
    func actionsRunInOrder() async {
        let rig = makeRig()
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        await rig.driver.handle(.webSocketConnected)
        await rig.driver.handle(.requestStarted(id: "r1"))
        await rig.driver.handle(.approvalRequired(requestId: "r1"))
        await rig.driver.handle(.ownerPaused)
        #expect(await rig.port.calls == [
            .connect(wakeId: "wake-1"),
            .notifyOwner(requestId: "r1"),
            .cancelActiveRequests,
            .close(code: 1000, reason: "paused"),
        ])
        #expect(await rig.driver.phase == .closing)

        await rig.driver.handle(linkState: .off)
        #expect(await rig.driver.phase == .paused)
        #expect(rig.reports.items == [.wakeServed(wakeId: "wake-1"), .wakeFinished(wakeId: "wake-1", outcome: .served)])
    }

    @Test("An event sent while an action is running waits for that action")
    func eventsWaitForRunningActions() async {
        let rig = makeRig()
        let gate = TestGate()
        await rig.port.holdCancelActiveRequests(until: gate)
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        await rig.driver.handle(.webSocketConnected)
        await rig.driver.handle(.requestStarted(id: "r1"))

        let pausing = Task { await rig.driver.handle(.ownerPaused) }
        await rig.port.waitForCalls(2)
        let resuming = Task { await rig.driver.handle(.ownerResumed) }
        await settleDriverTasks()
        #expect(await rig.port.calls == [.connect(wakeId: "wake-1"), .cancelActiveRequests])

        await gate.open()
        await pausing.value
        await resuming.value
        #expect(await rig.port.calls == [
            .connect(wakeId: "wake-1"),
            .cancelActiveRequests,
            .close(code: 1000, reason: "paused"),
        ])
        #expect(await rig.driver.phase == .closing)
    }

    @Test("A background connect timeout closes and connects again, and the old socket's off is ignored")
    func connectTimeoutRetries() async throws {
        let rig = makeRig()
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        await rig.sleeper.waitForSleeps(2)
        let connectTimeout = try await requireSleepIndex(rig, durationMs: 15_000)

        rig.clock.set(16_000)
        await rig.sleeper.wake(connectTimeout)
        await rig.sleeper.waitForSleeps(3)
        #expect(await rig.sleeper.durations.last == 500)
        rig.clock.set(16_500)
        await rig.sleeper.wake(2)
        await rig.port.waitForCalls(3)
        #expect(await rig.port.calls == [
            .connect(wakeId: "wake-1"),
            .close(code: 1000, reason: "idle"),
            .connect(wakeId: "wake-1"),
        ])

        await rig.driver.handle(linkState: .off)
        #expect(await rig.driver.phase == .connecting)
        #expect(await rig.port.calls.count == 3)
        #expect(rig.reports.items.isEmpty)
    }

    @Test("A cancelled timer never fires, even when its sleep ends")
    func cancelledTimerNeverFires() async throws {
        let rig = makeRig(sleeper: ManualSleeper(ignoresCancellation: true))
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        await rig.sleeper.waitForSleeps(2)
        let connectTimeout = try await requireSleepIndex(rig, durationMs: 15_000)

        await rig.driver.handle(.webSocketConnected)
        await rig.sleeper.waitForCancel(of: connectTimeout)
        await rig.sleeper.wake(connectTimeout)
        await settleDriverTasks()

        #expect(await rig.port.calls == [.connect(wakeId: "wake-1")])
        #expect(await rig.driver.phase == .serving)
    }

    @Test("A replaced timer never fires, and its replacement does")
    func replacedTimerNeverFires() async throws {
        let rig = makeRig(sleeper: ManualSleeper(ignoresCancellation: true))
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        await rig.driver.handle(.webSocketConnected)
        await rig.sleeper.waitForSleeps(2)
        let firstEnd = try await requireSleepIndex(rig, durationMs: 27_000)

        rig.clock.set(4_000)
        await rig.driver.handle(.pushReceived(Self.wakeTwo, budgetMs: 30_000))
        await rig.sleeper.waitForSleeps(3)
        let secondEnd = try await requireSleepIndex(rig, durationMs: 27_000)
        #expect(secondEnd != firstEnd)
        await rig.sleeper.waitForCancel(of: firstEnd)

        await rig.sleeper.wake(firstEnd)
        await settleDriverTasks()
        #expect(await rig.port.calls == [.connect(wakeId: "wake-1")])
        #expect(await rig.driver.phase == .serving)

        rig.clock.set(31_000)
        await rig.sleeper.wake(secondEnd)
        await rig.port.waitForCalls(2)
        #expect(await rig.port.calls == [.connect(wakeId: "wake-1"), .close(code: 1000, reason: "background-budget")])
    }

    @Test("A report with no listener is logged and dropped")
    func reportWithoutListenerIsLogged() async {
        let rig = makeRig(machine: PushWakeMachine(phase: .paused), hasReportListener: false)
        await rig.driver.handle(.pushReceived(Self.wakeOne, budgetMs: 30_000))
        #expect(rig.failures.items == ["Push wake report dropped without a listener"])
        #expect(await rig.port.calls.isEmpty)
    }

    @Test("Forgetting the enrolment is reported")
    func forgetEnrolmentIsReported() async {
        let rig = makeRig()
        await rig.driver.handle(.enrolmentChanged(isEnrolled: false))
        #expect(await rig.driver.phase == .retired)
        #expect(rig.reports.items == [.enrolmentForgotten])
    }
}
