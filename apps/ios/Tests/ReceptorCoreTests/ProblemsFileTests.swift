import Foundation
import Testing
@testable import ReceptorCore

@Suite struct ProblemsFileTests {
    private static let claude = OwnerProblem(.agentSignedOut, subject: "claude")
    private static let codex = OwnerProblem(.agentSignedOut, subject: "codex")
    private static let limit = OwnerProblem(.usageLimit, subject: "requests-per-day")

    private static let file = ProblemsFile(
        record: ProblemRecord(
            told: [limit, claude],
            dismissed: [limit],
            changingSinceMs: [codex: 1_000],
            scheduledAtMs: [codex: 121_000]
        ),
        activityCheck: ActivityCheck(checkedAtMs: 2_000, alteration: ActivityAlteration(firstBadSeq: 12)),
        usagePause: UsagePause(limit: .requestsPerDay, resetAtMs: 3_000)
    )

    private func parse(_ text: String) throws -> ProblemsFile {
        try VersionedFile.parse(Data(text.utf8), as: ProblemsFile.self)
    }

    @Test func theStoredFormStaysTheSameAndReadsBack() throws {
        let stored = try String(decoding: VectorFiles.loadData("problems-v1-scheduled.json"), as: UTF8.self)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        #expect(try String(decoding: VersionedFile.build(Self.file), as: UTF8.self) == stored)
        #expect(try parse(stored) == Self.file)
    }

    @Test func aFileFromBeforeSchedulesWereKeptCountsItsNoticesAsScheduled() throws {
        #expect(try VersionedFile.parse(VectorFiles.loadData("problems-v1.json"), as: ProblemsFile.self) == Self.file)
        let stored = """
            {"version":1,"content":{"record":{"told":[],"dismissed":[],"changing":[\
            {"concern":"agent_signed_out","subject":"claude","sinceMs":1000},{"concern":"agent_signed_out","subject":"codex","sinceMs":121000}]}}}
            """
        #expect(try parse(stored).record.scheduledAtMs == [Self.claude: 121_000])
    }

    @Test func aFileWithNothingScheduledStaysThatWay() throws {
        let file = ProblemsFile(record: ProblemRecord(changingSinceMs: [Self.codex: 1_000]), activityCheck: nil, usagePause: nil)
        #expect(try VersionedFile.parse(VersionedFile.build(file), as: ProblemsFile.self) == file)
    }

    @Test func theAnswerAboutNotificationsIsKeptThroughLaterChanges() throws {
        let answered = Self.file.with(noticesAnsweredAtMs: 4_000)
        #expect(try VersionedFile.parse(VersionedFile.build(answered), as: ProblemsFile.self) == answered)
        #expect(answered.with(record: .empty).with(usagePause: UsagePause(limit: .requestsPerDay, resetAtMs: 1)).noticesAnsweredAtMs == 4_000)
    }

    @Test func anEmptyFileReadsBack() throws {
        #expect(try VersionedFile.parse(VersionedFile.build(ProblemsFile.empty), as: ProblemsFile.self) == .empty)
    }

    @Test func storedConcernsNeverMove() {
        #expect(ProblemConcern.allCases.map(\.key) == [
            "phone_not_linked", "agent_signed_out", "ios_access_off", "activity_changed", "usage_limit",
        ])
    }

    @Test func aConcernFromAnotherBuildIsLeftOut() throws {
        let stored = """
            {"version":1,"content":{"record":{"told":[{"concern":"future","subject":""},{"concern":"agent_signed_out","subject":"claude"}],\
            "dismissed":[],"changing":[{"concern":"future","subject":"","sinceMs":1}]}}}
            """
        #expect(try parse(stored) == ProblemsFile(record: ProblemRecord(told: [Self.claude]), activityCheck: nil, usagePause: nil))
    }

    @Test func aDamagedFileIsRefused() {
        #expect(throws: (any Error).self) { try parse("not json") }
        #expect(throws: (any Error).self) { try parse(#"{"version":1,"content":{"record":{}}}"#) }
        #expect(throws: VersionedFileError.newerVersion(2)) { try parse(#"{"version":2,"content":{}}"#) }
    }
}
