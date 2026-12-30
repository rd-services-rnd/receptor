import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
final class OwnerProblemsTests {
    private static let claude = NamedAgent(id: "c1", name: "Claude")
    private static let codex = NamedAgent(id: "c2", name: "Codex")
    private static let signedOutId = ProblemNotice.toId(.agentSignedOut)
    private static let usageId = ProblemNotice.toId(.usageLimit)

    private let temporary: TemporaryFolder

    init() throws {
        temporary = try TemporaryFolder()
    }

    deinit {
        temporary.delete()
    }

    @Test func aProblemIsScheduledForTheEndOfItsTwoMinutesWithItsOwnIdAndThread() async throws {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked

        await scenario.problems.check()

        let words = ProblemWords.buildNotLinked(deviceNoun: DeviceWord.noun)
        #expect(scenario.centre.added == [FakeNoticeCentre.Added(
            id: "problem.phone_not_linked",
            threadId: "problems",
            title: words.title,
            body: words.text,
            waitSeconds: ProblemsScenario.settleSeconds
        )])
        #expect(ProblemNotice.threadId != RequestNotice.threadId)
    }

    @Test func checkingAgainDoesNotAddTheSameNoticeTwice() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked
        await scenario.problems.check()

        await scenario.checkAfter(ms: 30_000)
        await scenario.checkAfter(ms: 30_000)

        #expect(scenario.centre.added.count == 1)
    }

    @Test func aRestartKeepsTheTimeANoticeIsDue() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked
        await scenario.problems.check()

        await scenario.restart()
        await scenario.checkAfter(ms: 50_000)

        #expect(scenario.notLinkedNotice?.waitSeconds == ProblemsScenario.settleSeconds - 50)
        #expect(scenario.centre.pending.count == 1)
    }

    @Test func aNoticeShownWhileSuspendedIsNotPostedAgainAfterARestart() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked
        await scenario.problems.check()
        scenario.centre.deliverPending()

        await scenario.restart()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs)
        await scenario.restart()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs * 10)

        #expect(scenario.centre.added.count == 1)
        #expect(scenario.centre.delivered.count == 1)
    }

    @Test func aFixWithinTwoMinutesTakesThePendingNoticeAway() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked
        await scenario.problems.check()

        scenario.link = .linked
        await scenario.checkAfter(ms: 60_000)

        #expect(scenario.centre.pending.isEmpty)
    }

    @Test func aFixTakesTheDeliveredNoticeAway() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked
        await scenario.problems.check()
        scenario.centre.deliverPending()

        scenario.link = .linked
        await scenario.checkAfter(ms: ProblemsScenario.settleMs)

        #expect(scenario.centre.delivered.isEmpty)
    }

    @Test func pausingEverythingTakesThePendingNoticeAway() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked
        await scenario.problems.check()

        scenario.canTell = false
        await scenario.checkAfter(ms: 1000)

        #expect(scenario.centre.pending.isEmpty)
        #expect(scenario.problems.facts.link == .notLinked)
    }

    @Test func anAgentThatJoinsUpdatesThePendingWordsAndKeepsTheTime() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.signedOut = [Self.claude]
        await scenario.problems.check()

        scenario.signedOut = [Self.claude, Self.codex]
        await scenario.checkAfter(ms: 60_000)

        let pending = scenario.centre.pending[Self.signedOutId]
        #expect(pending?.title == "\(NameList.build(["Claude", "Codex"])) can’t reach this \(DeviceWord.noun)")
        #expect(pending?.body == ProblemWords.openToReconnect)
        #expect(pending?.waitSeconds == ProblemsScenario.settleSeconds - 60)
    }

    @Test func withoutPermissionAProblemIsOnlyACardAndIsNotLoggedAsAFailure() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.centre.setPermission(.refused)
        scenario.accessOff = [.location]

        await scenario.problems.check()

        #expect(scenario.centre.added.isEmpty)
        #expect(scenario.problems.facts.accessOff == [.location])
        #expect(scenario.problems.noticePermission == .refused)
    }

    @Test(arguments: [NoticePermission.notAsked, .refused])
    func notificationsAreOfferedUntilTheOwnerAnswersEvenAfterReceptorCloses(permission: NoticePermission) async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        #expect(!scenario.problems.isNoticesOfferDue)
        scenario.centre.setPermission(permission)
        await scenario.problems.check()
        #expect(scenario.problems.isNoticesOfferDue)

        scenario.problems.answerNoticesOffer()
        #expect(!scenario.problems.isNoticesOfferDue)
        await scenario.restart()
        await scenario.problems.check()

        #expect(!scenario.problems.isNoticesOfferDue)
    }

    @Test func allowedNotificationsAreNeverOffered() async {
        let scenario = ProblemsScenario(folder: temporary.folder)

        await scenario.problems.check()

        #expect(!scenario.problems.isNoticesOfferDue)
    }

    @Test func permissionGivenDuringTheTwoMinutesStillSchedulesTheNotice() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.centre.setPermission(.notAsked)
        scenario.link = .notLinked
        await scenario.problems.check()
        #expect(scenario.problems.noticePermission == .notAsked)

        scenario.centre.setPermission(.allowed)
        await scenario.checkAfter(ms: 20_000)

        #expect(scenario.notLinkedNotice?.waitSeconds == ProblemsScenario.settleSeconds - 20)
    }

    @Test func aNoticeIosWouldNotTakeIsTriedAgainAtTheNextCheck() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.centre.setAddFailing(true)
        scenario.link = .notLinked
        await scenario.problems.check()

        scenario.centre.setAddFailing(false)
        await scenario.checkAfter(ms: 10_000)

        #expect(scenario.notLinkedNotice != nil)
    }

    @Test func aNoticeIosRefusedIsStillToldWhenTheNextCheckIsLate() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.centre.setAddFailing(true)
        scenario.link = .notLinked
        await scenario.problems.check()

        await scenario.checkAfter(ms: ProblemsScenario.settleMs * 2)
        await scenario.restart()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs)
        #expect(scenario.centre.added.isEmpty)
        scenario.centre.setAddFailing(false)
        await scenario.checkAfter(ms: 1_000)

        #expect(scenario.notLinkedNotice?.waitSeconds == 1)
        scenario.centre.deliverPending()
        await scenario.restart()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs)
        #expect(scenario.centre.added.count == 1)
    }

    @Test func permissionGivenLongAfterTheTwoMinutesStillTellsTheOwnerOnce() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.centre.setPermission(.refused)
        scenario.link = .notLinked
        await scenario.problems.check()
        await scenario.restart()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs * 10)

        scenario.centre.setPermission(.allowed)
        await scenario.checkAfter(ms: 1_000)
        await scenario.checkAfter(ms: 500)
        #expect(scenario.centre.added.map(\.waitSeconds) == [1])
        scenario.centre.deliverPending()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs)

        #expect(scenario.centre.added.count == 1)
        #expect(scenario.centre.delivered.count == 1)
    }

    @Test func aNoticeBuild9MayHaveShownIsNotRepeated() async throws {
        let sinceMs = ProblemsScenario.startMs - ProblemsScenario.settleMs * 3
        let stored = #"{"version":1,"content":{"record":{"told":[],"dismissed":[],"changing":[{"concern":"phone_not_linked","subject":"","sinceMs":\#(sinceMs)}]}}}"#
        try Data(stored.utf8).write(to: temporary.folder.fileUrl(.problems))
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked

        await scenario.problems.check()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs)

        #expect(scenario.centre.added.isEmpty)
    }

    @Test func aUsageLimitIsShownUntilItsReset() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        await scenario.problems.recordUsageLimit(Self.buildLimit(resetsInSeconds: 3600))
        let pause = UsagePause(limit: .requestsPerDay, resetAtMs: ProblemsScenario.startMs + 3_600_000)
        #expect(scenario.problems.facts.usagePause == pause)
        #expect(scenario.centre.pending[Self.usageId]?.title == ProblemWords.buildUsageLimit(pause).title)
        scenario.centre.deliverPending()

        await scenario.checkAfter(ms: 3_600_000)

        #expect(scenario.problems.facts.usagePause == nil)
        #expect(scenario.centre.delivered.isEmpty)
    }

    @Test func aUsageLimitThatEndsWithinTwoMinutesIsNotNotified() async {
        let scenario = ProblemsScenario(folder: temporary.folder)

        await scenario.problems.recordUsageLimit(Self.buildLimit(resetsInSeconds: 60))

        #expect(scenario.problems.facts.usagePause != nil)
        #expect(scenario.centre.added.isEmpty)
    }

    @Test func aUsageLimitThatNowEndsSoonerLosesItsPendingNotice() async {
        let scenario = ProblemsScenario(folder: temporary.folder)
        await scenario.problems.recordUsageLimit(Self.buildLimit(resetsInSeconds: 3600))

        await scenario.problems.recordUsageLimit(Self.buildLimit(resetsInSeconds: 60))

        #expect(scenario.centre.pending.isEmpty)
    }

    @Test func dismissingTakesTheNoticeAwayAndStaysDismissedAfterARestart() async throws {
        let scenario = ProblemsScenario(folder: temporary.folder)
        await scenario.problems.recordUsageLimit(Self.buildLimit(resetsInSeconds: 3600))
        let problem = try #require(scenario.problems.facts.usagePause?.problem)

        await scenario.problems.dismiss(problem)
        #expect(scenario.centre.pending.isEmpty)
        await scenario.restart()
        await scenario.checkAfter(ms: ProblemsScenario.settleMs)

        #expect(scenario.problems.isDismissed(problem))
        #expect(scenario.centre.added.count == 1)
    }

    @Test func changedActivityIsFoundAndToldOnce() async {
        let scenario = ProblemsScenario(
            folder: temporary.folder,
            verification: AuditVerification(isOk: false, entries: 9, firstBadSeq: 4)
        )
        await scenario.problems.check()
        while scenario.problems.facts.alteration == nil {
            await Task.yield()
        }
        await scenario.problems.check()

        #expect(scenario.problems.facts.alteration == ActivityAlteration(firstBadSeq: 4))
        #expect(scenario.centre.added.map(\.title) == [ProblemWords.activityChanged.title])
    }

    @Test func aDamagedRecordStartsEmptyAndIsKeptAside() async throws {
        let damaged = Data("not json".utf8)
        try damaged.write(to: temporary.folder.fileUrl(.problems))
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked

        await scenario.problems.check()

        #expect(scenario.notLinkedNotice?.waitSeconds == ProblemsScenario.settleSeconds)
        #expect(try Data(contentsOf: temporary.folder.fileUrl(.problemsUnreadable)) == damaged)
    }

    @Test func aRecordThatCannotBeSavedShowsTheCardWithoutANotice() async throws {
        let newer = Data(#"{"version":99,"content":{}}"#.utf8)
        try newer.write(to: temporary.folder.fileUrl(.problems))
        let scenario = ProblemsScenario(folder: temporary.folder)
        scenario.link = .notLinked

        await scenario.problems.check()

        #expect(scenario.problems.facts.link == .notLinked)
        #expect(scenario.centre.added.isEmpty)
        #expect(try Data(contentsOf: temporary.folder.fileUrl(.problems)) == newer)
    }

    private static func buildLimit(resetsInSeconds: Int64) -> GatewayUsageLimit {
        GatewayUsageLimit(limit: .requestsPerDay, used: 10, allowed: 10, resetsInSeconds: resetsInSeconds)
    }
}
