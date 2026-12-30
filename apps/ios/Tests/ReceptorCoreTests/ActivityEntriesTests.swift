import Foundation
import ReceptorCore
import Testing

@Suite("Activity entries") struct ActivityEntriesTests {
    private static let agent = "c1"
    private static let line = "receptor files fetch https://mcp.receptor.sh/f/device.token"

    private static func entry(_ seq: Int64, actor: String = agent, action: OwnerAuditAction, detail: String, outcome: String = AuditLog.okOutcome) -> AuditEntry {
        AuditEntry(seq: seq, ts: seq, actor: actor, action: action.key, detail: detail, outcome: outcome, prev: "", hash: "")
    }

    @Test func oneFetchShowsOneLineNamingTheSource() {
        let fetch = Self.entry(1, action: .filesFetch, detail: "kitchen")
        let command = Self.entry(2, action: .cmd, detail: Self.line)
        #expect(ActivityEntries.listShown([command, fetch]) == [fetch])
    }

    @Test func aFetchRefusedBeforeItStartedKeepsItsCommandLine() {
        let command = Self.entry(1, action: .cmd, detail: Self.line, outcome: "usage")
        #expect(ActivityEntries.listShown([command]) == [command])
    }

    @Test func eachFetchKeepsOneLineWhenAnotherAgentRunsInBetween() {
        let fetch = Self.entry(1, action: .filesFetch, detail: "kitchen")
        let other = Self.entry(2, actor: "c2", action: .cmd, detail: "receptor status")
        let command = Self.entry(3, action: .cmd, detail: Self.line)
        let refused = Self.entry(4, action: .cmd, detail: Self.line, outcome: "usage")
        #expect(ActivityEntries.listShown([refused, command, other, fetch]) == [refused, other, fetch])
    }

    @Test func aCutOffSendKeepsOnlyTheLineThatSaysSo() {
        let started = Self.entry(1, action: .filesDownload, detail: "a.pdf")
        let cutOff = Self.entry(2, action: .filesDownload, detail: "a.pdf", outcome: FileLinkAnswers.cutOffOutcome)
        #expect(ActivityEntries.listShown([cutOff, started]) == [cutOff])
    }

    @Test func aSendThatFinishedKeepsItsLine() {
        let sent = Self.entry(1, action: .filesDownload, detail: "a.pdf")
        #expect(ActivityEntries.listShown([sent]) == [sent])
    }

    @Test func eachTryAtASendKeepsOneLineWithItsOwnResult() {
        let started = Self.entry(1, action: .filesDownload, detail: "a.pdf")
        let cutOff = Self.entry(2, action: .filesDownload, detail: "a.pdf", outcome: FileLinkAnswers.cutOffOutcome)
        let sent = Self.entry(3, action: .filesDownload, detail: "a.pdf")
        #expect(ActivityEntries.listShown([sent, cutOff, started]) == [sent, cutOff])
    }

    @Test func aCutOffSendNeverHidesAnotherFileOrAnotherAgentsSend() {
        let otherFile = Self.entry(1, action: .filesDownload, detail: "b.pdf")
        let otherAgent = Self.entry(2, actor: "c2", action: .filesDownload, detail: "a.pdf")
        let started = Self.entry(3, action: .filesDownload, detail: "a.pdf")
        let cutOff = Self.entry(4, action: .filesDownload, detail: "a.pdf", outcome: FileLinkAnswers.cutOffOutcome)
        #expect(ActivityEntries.listShown([cutOff, started, otherAgent, otherFile]) == [cutOff, otherAgent, otherFile])
    }

    @Test func aCutOffSendWhoseStartIsTooOldToShowKeepsItsLine() {
        let cutOff = Self.entry(9, action: .filesDownload, detail: "a.pdf", outcome: FileLinkAnswers.cutOffOutcome)
        #expect(ActivityEntries.listShown([cutOff]) == [cutOff])
    }

    @Test func otherCommandsAreAllShown() {
        let fetch = Self.entry(1, action: .filesFetch, detail: "kitchen")
        let command = Self.entry(2, action: .cmd, detail: "receptor files list")
        #expect(ActivityEntries.listShown([command, fetch]) == [command, fetch])
    }

    @Test(arguments: [
        ("receptor calendar events --days 31", AuditLog.okOutcome, true), ("receptor photos search cats", AuditLog.okOutcome, true),
        ("receptor skill", AuditLog.okOutcome, false), ("receptor status", AuditLog.okOutcome, false),
        ("receptor perms", AuditLog.okOutcome, false), ("receptor calendar events", "error", false),
    ])
    func anAgentHasAnAnswerOnlyOnceSomethingWasRead(line: String, outcome: String, isAnswer: Bool) {
        #expect(ActivityEntries.isAnswer(Self.entry(1, action: .cmd, detail: line, outcome: outcome)) == isAnswer)
    }

    @Test func aSignInOrARequestIsNoAnswer() {
        #expect(!ActivityEntries.isAnswer(Self.entry(1, action: .confirm, detail: "receptor calendar events")))
    }

    @Test func aCommandLineNamesItsCommandWithOrWithoutThePrefix() {
        #expect(IosCommand.find(line: Self.line) == .filesFetch)
        #expect(IosCommand.find(line: "files fetch x") == .filesFetch)
        #expect(IosCommand.find(line: "receptor files list") == .filesList)
        #expect(IosCommand.find(line: "ls -la") == nil)
    }
}
