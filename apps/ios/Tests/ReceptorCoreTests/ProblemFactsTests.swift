import Testing
import ReceptorProtocol
@testable import ReceptorCore

@Suite struct ProblemFactsTests {
    private static let nowMs: Int64 = 1_000_000
    private static let pause = UsagePause(limit: .bytesPerMonth, resetAtMs: nowMs + 1)
    private static let device = ProblemFacts(
        link: .notLinked,
        signedOut: [NamedAgent(id: "c1", name: "Claude")],
        accessOff: [.location]
    )

    @Test func everyFactIsAProblemNamedByWhatItIsAbout() {
        let file = ProblemsFile(
            record: .empty,
            activityCheck: ActivityCheck(checkedAtMs: 1, alteration: ActivityAlteration(firstBadSeq: 12)),
            usagePause: Self.pause
        )
        #expect(Self.device.with(file, nowMs: Self.nowMs).problems == [
            OwnerProblem(.phoneNotLinked),
            OwnerProblem(.agentSignedOut, subject: "c1"),
            OwnerProblem(.iosAccessOff, subject: "location"),
            OwnerProblem(.activityChanged, subject: "12"),
            OwnerProblem(.usageLimit, subject: "bytes-per-month"),
        ])
    }

    @Test func aUsageLimitEndsAtItsReset() {
        let file = ProblemsFile(record: .empty, activityCheck: nil, usagePause: Self.pause)
        #expect(Self.device.with(file, nowMs: Self.nowMs).usagePause == Self.pause)
        #expect(Self.device.with(file, nowMs: Self.pause.resetAtMs).usagePause == nil)
        #expect(Self.device.toReading(lastUsagePause: Self.pause).endedAtMs == [Self.pause.problem: Self.pause.resetAtMs])
    }

    @Test(arguments: [(LinkReading.unknown, true), (.linked, false), (.notLinked, false), (.noAddress, false)])
    func onlyAnUnreadLinkIsUnknown(link: LinkReading, isUnknown: Bool) {
        let reading = ProblemFacts(link: link, signedOut: [], accessOff: []).toReading(lastUsagePause: nil)
        #expect(reading.unknown == (isUnknown ? [.phoneNotLinked] : []))
        #expect(reading.current == (link == .notLinked ? [OwnerProblem(.phoneNotLinked)] : []))
    }

    @Test func aReportedLimitKeepsWhenItResets() {
        #expect(UsagePause.find(buildLimit(resetsInSeconds: 60), nowMs: Self.nowMs)
            == UsagePause(limit: .requestsPerDay, resetAtMs: Self.nowMs + 60_000))
        #expect(UsagePause.find(buildLimit(resetsInSeconds: 31 * 86_400), nowMs: 0) != nil)
        #expect(UsagePause.find(buildLimit(resetsInSeconds: 31 * 86_400 + 1), nowMs: 0) == nil)
        #expect(UsagePause.find(buildLimit(resetsInSeconds: .max), nowMs: Self.nowMs) == nil)
    }

    @Test func activityIsCheckedOnceADay() {
        let last = ActivityCheck(checkedAtMs: Self.nowMs, alteration: nil)
        #expect(ActivityCheck.isDue(after: nil, nowMs: Self.nowMs))
        #expect(!ActivityCheck.isDue(after: last, nowMs: Self.nowMs + ActivityCheck.intervalMs - 1))
        #expect(ActivityCheck.isDue(after: last, nowMs: Self.nowMs + ActivityCheck.intervalMs))
        #expect(ActivityCheck.isDue(after: last, nowMs: Self.nowMs - 1))
    }

    @Test func onlyAFailedCheckIsAnAlteration() {
        let passed = AuditVerification(isOk: true, entries: 3, firstBadSeq: nil)
        let failed = AuditVerification(isOk: false, entries: 3, firstBadSeq: 2)
        #expect(ActivityCheck.build(passed, atMs: 5) == ActivityCheck(checkedAtMs: 5, alteration: nil))
        #expect(ActivityCheck.build(failed, atMs: 5).alteration == ActivityAlteration(firstBadSeq: 2))
    }

    private func buildLimit(resetsInSeconds: Int64) -> GatewayUsageLimit {
        GatewayUsageLimit(limit: .requestsPerDay, used: 1, allowed: 1, resetsInSeconds: resetsInSeconds)
    }
}
