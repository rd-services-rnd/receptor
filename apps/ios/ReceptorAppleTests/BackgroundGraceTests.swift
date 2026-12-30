import ReceptorCore
import Synchronization
import Testing
import UIKit
@testable import Receptor

@MainActor
struct BackgroundGraceTests {
    @MainActor private final class System {
        var expiries: [BackgroundGrace.Expiry] = []
        var ended: [UIBackgroundTaskIdentifier] = []
        let events = Mutex<[ConnectionEvent.Kind]>([])
        var history: [ConnectionEvent.Kind] { events.withLock { $0 } }

        func grace(refused: Bool = false, budgetMs: Int64? = 25_000, timeLeftMs: Int64? = nil) -> BackgroundGrace {
            BackgroundGrace(
                budgetMs: budgetMs,
                record: { [self] event in events.withLock { $0.append(event) } },
                findTimeLeftMs: { timeLeftMs },
                start: { expire in
                    self.expiries.append(expire)
                    return refused ? .invalid : UIBackgroundTaskIdentifier(rawValue: .init(self.expiries.count))
                },
                stop: { self.ended.append($0) }
            )
        }
    }

    @Test func expiryStartsCleanupBeforeEndingTheTask() {
        let system = System()
        let hold = system.grace()
        hold.begin { #expect(system.ended.isEmpty) }
        system.expiries[0]()
        #expect(system.ended.count == 1)
    }

    @Test func theCardsHoldLastsForAllTheTimeSoTheCardCanEnd() async throws {
        let system = System()
        let cardHold = BackgroundGrace(
            endMarginMs: 0,
            findTimeLeftMs: { 1_200 },
            start: { _ in UIBackgroundTaskIdentifier(rawValue: 1) },
            stop: { system.ended.append($0) }
        )
        #expect(cardHold.begin {} == 1_200)
        try await Task.sleep(for: .milliseconds(500))
        #expect(system.ended.isEmpty)
        try await Task.sleep(for: .milliseconds(1_200))
        #expect(system.ended.count == 1)
    }

    @Test func oldExpiryCannotEndANewTaskOrAnOverlappingWake() {
        let system = System()
        let scene = system.grace()
        let push = system.grace()
        scene.begin { Issue.record("Stale expiry") }
        push.begin { }
        scene.begin { }
        system.expiries[0]()
        system.expiries[1]()
        push.end()
        #expect(!scene.expired)
        #expect(push.expired)
        #expect(system.ended.map(\.rawValue) == [1, 2])
        scene.end()
        #expect(system.ended.map(\.rawValue) == [1, 2, 3])
    }

    @Test func lastWakeStartsCloseBeforeReleasingItsHoldAndAnswering() async {
        let system = System()
        let hold = system.grace()
        let waiters = PushWakeWaiters()
        var closed = false
        hold.begin {
            waiters.expire(ObjectIdentifier(hold)) {
                #expect(system.ended.isEmpty)
                #expect(waiters.isEmpty)
                closed = true
            }
        }
        let result = await waiters.wait(for: "w", grace: hold) { system.expiries[0]() }
        #expect(result == nil)
        #expect(closed)
        #expect(system.ended.count == 1)
    }

    @Test func aWakeThatRunsOutLeavesTheConnectionToTheLongerLeavingHold() async {
        let system = System()
        let leaving = system.grace(budgetMs: nil, timeLeftMs: 29_500)
        let wake = system.grace()
        let waiters = PushWakeWaiters()
        var canClose: [Bool] = []
        leaving.begin { canClose.append(waiters.canClose(isForeground: false, leaving: leaving)) }
        wake.begin {
            waiters.expire(ObjectIdentifier(wake)) { canClose.append(waiters.canClose(isForeground: false, leaving: leaving)) }
        }
        _ = await waiters.wait(for: "w", grace: wake) { system.expiries[1]() }
        #expect(canClose == [false])

        system.expiries[0]()
        #expect(canClose == [false, true])
    }

    @Test func aLeavingHoldThatRunsOutLeavesTheConnectionToTheWake() async {
        let system = System()
        let leaving = system.grace(budgetMs: nil, timeLeftMs: 29_500)
        let wake = system.grace()
        let waiters = PushWakeWaiters()
        leaving.begin { #expect(!waiters.canClose(isForeground: false, leaving: leaving)) }
        wake.begin {}
        _ = await waiters.wait(for: "w", grace: wake) {
            system.expiries[0]()
            waiters.finish("w", outcome: .served)
        }
        #expect(waiters.canClose(isForeground: false, leaving: leaving))
        #expect(!waiters.canClose(isForeground: true, leaving: leaving))
        wake.end()
    }

    @Test func aHoldSaysHowMuchTimeIsLeftOnlyWhileItHolds() {
        let system = System()
        let hold = system.grace(budgetMs: nil, timeLeftMs: 29_500)
        #expect(hold.timeLeftMs == 0)
        hold.begin {}
        #expect((29_000...29_500).contains(hold.timeLeftMs))
        hold.end()
        #expect(hold.timeLeftMs == 0)
        let refused = system.grace(refused: true)
        refused.begin {}
        #expect(refused.timeLeftMs == 0)
        refused.end()
    }

    @Test func expiryBeforeRegistrationReturnsStillReleasesExactlyOnce() {
        let system = System()
        let hold = BackgroundGrace(
            budgetMs: 25_000,
            start: { expire in
                expire()
                return UIBackgroundTaskIdentifier(rawValue: 1)
            },
            stop: { system.ended.append($0) }
        )
        hold.begin {}
        #expect(hold.expired)
        #expect(system.ended.count == 1)
        hold.end()
        #expect(system.ended.count == 1)
    }

    @Test func refusalLeavesTheWakeDeadlineInPlace() async {
        let system = System()
        let hold = system.grace(refused: true, budgetMs: 1)
        let waiters = PushWakeWaiters()
        hold.begin { _ = waiters.expire(ObjectIdentifier(hold)) }
        let outcome = await waiters.wait(for: "w", grace: hold) {}
        hold.end()
        #expect(outcome == nil)
        #expect(waiters.isEmpty)
        #expect(system.ended.isEmpty)
        #expect(system.history == [.backgroundTask(state: .refused)])
    }

    @Test func aHoldLastsAsLongAsIosAllowsAndSaysHowLongThatWas() {
        let system = System()
        let hold = system.grace(budgetMs: nil, timeLeftMs: 29_400)
        #expect(hold.begin {} == 29_400)
        hold.end()
        #expect(system.history == [.backgroundTask(state: .started, remainingMs: 29_400), .backgroundTask(state: .ended, remainingMs: 29_400)])
    }

    @Test func aHoldIosGaveNoTimeForStillSaysHowMuchWasLeftWhenItEnded() {
        var readings: [Int64?] = [nil, 6_200]
        let recorded = Mutex<[ConnectionEvent.Kind]>([])
        let hold = BackgroundGrace(
            record: { event in recorded.withLock { $0.append(event) } },
            findTimeLeftMs: { readings.removeFirst() },
            start: { _ in UIBackgroundTaskIdentifier(rawValue: 1) },
            stop: { _ in }
        )
        #expect(hold.begin {} == PushWake.wakeBudgetMs)
        hold.end()
        #expect(recorded.withLock { $0 } == [.backgroundTask(state: .started), .backgroundTask(state: .ended, remainingMs: 6_200)])
    }

    @Test func aHoldEndsItselfBeforeIosWould() async {
        let system = System()
        let hold = system.grace(budgetMs: nil, timeLeftMs: BackgroundGrace.endMarginMs + 20)
        await withCheckedContinuation { over in hold.begin { over.resume() } }
        #expect(hold.expired)
        #expect(system.ended.count == 1)
    }

    @Test func aHoldFallsBackToTheWakeTimeWhenIosGivesNoFigure() {
        let hold = System().grace(budgetMs: nil)
        #expect(hold.begin {} == PushWake.wakeBudgetMs)
        hold.end()
    }

    @Test func expiryDuringLookupCannotStartAConnection() async {
        let system = System()
        let hold = system.grace()
        hold.begin {}
        system.expiries[0]()
        let outcome = await PushWakeWaiters().wait(for: "w", grace: hold) { Issue.record("Expired push started") }
        #expect(outcome == nil)
        #expect(system.ended.count == 1)
    }

    @Test(arguments: [PushWakeOutcome.served, .paused, .idle, .failed, .retired, .noData])
    func everyOutcomeReleasesExactlyOnce(outcome: PushWakeOutcome) async {
        let system = System()
        let hold = system.grace()
        let waiters = PushWakeWaiters()
        hold.begin { Issue.record("Finished push expired") }
        let result = await waiters.wait(for: "w", grace: hold) { waiters.finish("w", outcome: outcome) }
        hold.end()
        system.expiries[0]()
        #expect(result == outcome)
        #expect(waiters.isEmpty)
        #expect(system.ended.count == 1)
        #expect(system.history == [.backgroundTask(state: .started), .backgroundTask(state: .ended)])
    }

    @Test func expiringOneDuplicateDoesNotEndTheOther() async {
        let system = System()
        let waiters = PushWakeWaiters()
        let first = system.grace()
        let second = system.grace()
        let ready = AsyncStream.makeStream(of: Void.self)
        first.begin { #expect(!waiters.expire(ObjectIdentifier(first))) }
        second.begin {}
        let initial = Task {
            await waiters.wait(for: "same", grace: first) { ready.continuation.finish() }
        }
        for await _ in ready.stream {}
        let expiry = Task {
            system.expiries[0]()
            waiters.finish("same", outcome: .served)
        }
        var forwarded = false
        let joined = await waiters.wait(for: "same", grace: second) {
            forwarded = waiters.isPending("same", startedBy: second)
        }
        #expect(forwarded)
        await expiry.value
        #expect(await initial.value == nil)
        #expect(joined == .served)
        #expect(system.ended.count == 1)
        second.end()
        #expect(system.ended.count == 2)
    }
}
