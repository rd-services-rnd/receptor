import Testing
@testable import ReceptorCore

@Suite struct ProblemTrackerTests {
    private static let settleMs = ProblemTracker.settleMs
    private static let shortestWaitMs = ProblemTracker.shortestWaitMs
    private static let nothing = ProblemNoticePlan()
    private let unlinked = OwnerProblem(.phoneNotLinked)
    private let claude = OwnerProblem(.agentSignedOut, subject: "claude")
    private let codex = OwnerProblem(.agentSignedOut, subject: "codex")
    private let limit = OwnerProblem(.usageLimit, subject: "requests-per-day")

    private func buildTracker(told: Set<OwnerProblem> = []) -> ProblemTracker {
        ProblemTracker(record: ProblemRecord(told: told))
    }

    private func restart(_ tracker: ProblemTracker) -> ProblemTracker {
        ProblemTracker(record: tracker.record)
    }

    private func due(_ concern: ProblemConcern, _ atMs: Int64) -> ProblemNoticePlan {
        ProblemNoticePlan(dueAtMs: [concern: atMs])
    }

    @Test func aProblemIsDueTwoMinutesAfterItBeganAndEachCheckKeepsThatTime() {
        var tracker = buildTracker()
        let expected = due(.phoneNotLinked, 1_000 + Self.settleMs)
        #expect(tracker.update([unlinked], nowMs: 1_000) == expected)
        #expect(tracker.update([unlinked], nowMs: 60_000) == expected)
        tracker = restart(tracker)
        #expect(tracker.update([unlinked], nowMs: 100_000) == expected)
        #expect(tracker.record.told.isEmpty)
    }

    @Test func aProblemWhoseTimePassedWhileSuspendedIsToldAndNotDueAgain() {
        var tracker = buildTracker()
        _ = tracker.update([unlinked], nowMs: 1_000)
        tracker = restart(tracker)
        #expect(tracker.update([unlinked], nowMs: 1_000 + Self.settleMs) == Self.nothing)
        #expect(tracker.record == ProblemRecord(told: [unlinked]))
        #expect(tracker.update([unlinked], nowMs: 9_000_000) == Self.nothing)
    }

    @Test func aNoticeThatWasNeverScheduledStaysDueAfterItsTimeAndARestart() {
        var tracker = buildTracker()
        _ = tracker.update([unlinked], isScheduled: false, nowMs: 1_000)
        tracker = restart(tracker)
        #expect(tracker.update([unlinked], isScheduled: false, nowMs: 900_000) == due(.phoneNotLinked, 900_000 + Self.shortestWaitMs))
        #expect(tracker.record.told.isEmpty)
        tracker = restart(tracker)
        let lateMs = 950_000 + Self.shortestWaitMs
        #expect(tracker.update([unlinked], nowMs: 950_000) == due(.phoneNotLinked, lateMs))
        #expect(tracker.update([unlinked], nowMs: lateMs - 1) == due(.phoneNotLinked, lateMs))
        #expect(tracker.update([unlinked], nowMs: lateMs) == Self.nothing)
        #expect(tracker.record == ProblemRecord(told: [unlinked]))
    }

    @Test func aProblemFixedBeforeItsNoticeWasScheduledIsForgotten() {
        var tracker = buildTracker()
        _ = tracker.update([unlinked], isScheduled: false, nowMs: 1_000)
        #expect(tracker.update([], nowMs: 900_000) == ProblemNoticePlan(cancelled: [.phoneNotLinked]))
        #expect(tracker.record == .empty)
    }

    @Test func anAgentThatOnlyTheRefusedNoticeNamedIsToldLater() {
        var tracker = buildTracker()
        _ = tracker.update([claude], nowMs: 1_000)
        _ = tracker.update([claude, codex], isScheduled: false, nowMs: 60_000)
        #expect(tracker.update([claude, codex], nowMs: 1_000 + Self.settleMs) == due(.agentSignedOut, 60_000 + Self.settleMs))
        #expect(tracker.record.told == [claude])
    }

    @Test func aLateAnswerFromIosDoesNotMarkAProblemThatHasStartedOver() {
        var tracker = buildTracker()
        let plan = tracker.update([unlinked], isScheduled: false, nowMs: 1_000)
        let planned = tracker.record
        _ = tracker.update([], nowMs: 2_000)
        _ = tracker.update([unlinked], isScheduled: false, nowMs: 3_000)
        tracker.markScheduled(plan.dueAtMs, planned: planned)
        #expect(tracker.record.scheduledAtMs.isEmpty)
    }

    @Test func aNoticeThatIsTakenBackIsNotCountedAsTold() {
        var tracker = buildTracker()
        _ = tracker.update([limit], nowMs: 1_000)
        tracker.unmarkScheduled([.usageLimit])
        _ = tracker.update([limit], isScheduled: false, nowMs: 900_000)
        #expect(tracker.record.told.isEmpty)
    }

    @Test func aProblemFixedWithinTwoMinutesIsCancelledAndStartsOver() {
        var tracker = buildTracker()
        _ = tracker.update([unlinked], nowMs: 1_000)
        #expect(tracker.update([], nowMs: 60_000) == ProblemNoticePlan(cancelled: [.phoneNotLinked]))
        #expect(tracker.record == .empty)
        #expect(tracker.update([unlinked], nowMs: 200_000) == due(.phoneNotLinked, 200_000 + Self.settleMs))
    }

    @Test func aProblemFixedAfterItsNoticeWasShownWhileSuspendedIsCleared() {
        var tracker = buildTracker()
        _ = tracker.update([unlinked], nowMs: 1_000)
        #expect(tracker.update([], nowMs: 500_000) == ProblemNoticePlan(cleared: [.phoneNotLinked]))
        #expect(tracker.record.told == [unlinked])
    }

    @Test func aFixThatDidNotLastStaysQuiet() {
        var tracker = buildTracker(told: [unlinked])
        #expect(tracker.update([], nowMs: 1_000) == ProblemNoticePlan(cleared: [.phoneNotLinked]))
        #expect(tracker.update([], nowMs: 2_000) == Self.nothing)
        #expect(tracker.update([unlinked], nowMs: 60_000) == Self.nothing)
        #expect(tracker.update([unlinked], nowMs: 900_000) == Self.nothing)
    }

    @Test func aProblemThatReturnsAfterALastingFixIsToldAgain() {
        var tracker = buildTracker(told: [unlinked])
        _ = tracker.update([], nowMs: 1_000)
        tracker = restart(tracker)
        #expect(tracker.update([unlinked], nowMs: 1_000 + Self.settleMs)
            == due(.phoneNotLinked, 1_000 + 2 * Self.settleMs))
    }

    @Test func aSecondAgentJoinsThePendingNoticeAndIsToldWithIt() {
        var tracker = buildTracker()
        let expected = due(.agentSignedOut, 1_000 + Self.settleMs)
        #expect(tracker.update([claude], nowMs: 1_000) == expected)
        #expect(tracker.update([claude, codex], nowMs: 60_000) == expected)
        #expect(tracker.update([claude, codex], nowMs: 1_000 + Self.settleMs) == Self.nothing)
        #expect(tracker.record.told == [claude, codex])
    }

    @Test func aSecondAgentAfterTheNoticeGetsItsOwnTwoMinutes() {
        var tracker = buildTracker()
        _ = tracker.update([claude], nowMs: 1_000)
        #expect(tracker.update([claude, codex], nowMs: 500_000) == due(.agentSignedOut, 500_000 + Self.settleMs))
        #expect(tracker.record.told == [claude])
    }

    @Test func theAgentThatStartedAPendingNoticeCanLeaveIt() {
        var tracker = buildTracker()
        _ = tracker.update([claude], nowMs: 1_000)
        _ = tracker.update([claude, codex], nowMs: 60_000)
        #expect(tracker.update([codex], nowMs: 61_000) == due(.agentSignedOut, 60_000 + Self.settleMs))
    }

    @Test func oneAgentComingBackClearsTheNoticeThatNamedBoth() {
        var tracker = buildTracker(told: [claude, codex])
        #expect(tracker.update([codex], nowMs: 1_000) == ProblemNoticePlan(cleared: [.agentSignedOut]))
        #expect(tracker.update([codex], nowMs: 2_000) == Self.nothing)
    }

    @Test func nothingIsToldWhilePausedAndTheWaitStartsOverAfter() {
        var tracker = buildTracker()
        _ = tracker.update([unlinked], nowMs: 1_000)
        #expect(tracker.update([unlinked], canTell: false, nowMs: 60_000) == ProblemNoticePlan(cancelled: [.phoneNotLinked]))
        #expect(tracker.update([unlinked], canTell: false, nowMs: 900_000) == Self.nothing)
        #expect(tracker.update([unlinked], nowMs: 1_000_000) == due(.phoneNotLinked, 1_000_000 + Self.settleMs))
    }

    @Test func aProblemFixedWhilePausedIsStillCleared() {
        var tracker = buildTracker(told: [claude])
        #expect(tracker.update([], canTell: false, nowMs: 1_000) == ProblemNoticePlan(cleared: [.agentSignedOut]))
    }

    @Test func aStateThatIsNotKnownYetChangesNothing() {
        let unknown = ProblemReading(current: [], unknown: [.phoneNotLinked])
        var pending = buildTracker()
        _ = pending.update([unlinked], nowMs: 1_000)
        #expect(pending.update(unknown, canTell: true, nowMs: 60_000) == due(.phoneNotLinked, 1_000 + Self.settleMs))

        var told = buildTracker(told: [unlinked])
        #expect(told.update(unknown, canTell: true, nowMs: 1_000) == Self.nothing)
        #expect(told.update(unknown, canTell: true, nowMs: 900_000) == Self.nothing)
        #expect(told.record == ProblemRecord(told: [unlinked]))
    }

    @Test func aPauseCancelsANoticeEvenWhenItsStateIsNotKnown() {
        var tracker = buildTracker()
        _ = tracker.update([unlinked], nowMs: 1_000)
        let unknown = ProblemReading(current: [], unknown: [.phoneNotLinked])
        #expect(tracker.update(unknown, canTell: false, nowMs: 60_000) == ProblemNoticePlan(cancelled: [.phoneNotLinked]))
        #expect(tracker.record == .empty)
    }

    @Test func aProblemWithAKnownEndIsForgottenAtOnceWhenItEndedLongAgo() {
        var tracker = buildTracker(told: [limit])
        let reading = ProblemReading(current: [], endedAtMs: [limit: 1_000])
        #expect(tracker.update(reading, canTell: true, nowMs: 1_000 + Self.settleMs) == ProblemNoticePlan(cleared: [.usageLimit]))
        #expect(tracker.record == .empty)
    }

    @Test func aDismissedProblemIsNeverDueAndIsForgottenOnceReallyFixed() {
        var tracker = buildTracker()
        _ = tracker.update([limit], nowMs: 1_000)
        tracker.dismiss(limit)
        #expect(tracker.update([limit], nowMs: 2_000) == Self.nothing)
        #expect(tracker.record == ProblemRecord(told: [limit], dismissed: [limit]))
        _ = tracker.update([], nowMs: 3_000)
        _ = tracker.update([limit], nowMs: 4_000)
        #expect(tracker.record.dismissed == [limit])
        _ = tracker.update([], nowMs: 5_000)
        _ = tracker.update([], nowMs: 5_000 + Self.settleMs)
        #expect(tracker.record == .empty)
    }

    @Test func aClockSetBackNeverDelaysANotice() {
        var tracker = buildTracker()
        _ = tracker.update([unlinked], nowMs: 9_000_000)
        #expect(tracker.update([unlinked], nowMs: 1_000) == due(.phoneNotLinked, 1_000 + Self.settleMs))
    }
}

extension ProblemTracker {
    fileprivate mutating func update(
        _ current: Set<OwnerProblem>,
        canTell: Bool = true,
        isScheduled: Bool = true,
        nowMs: Int64
    ) -> ProblemNoticePlan {
        let plan = update(ProblemReading(current: current), canTell: canTell, nowMs: nowMs)
        if isScheduled {
            markScheduled(plan.dueAtMs, planned: record)
        }
        return plan
    }
}
