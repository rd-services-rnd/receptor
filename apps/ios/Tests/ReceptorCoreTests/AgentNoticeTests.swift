import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private final class MovingClock: Clock, @unchecked Sendable {
    var ms: Int64 = 1_000_000

    func nowMs() -> Int64 {
        ms
    }
}

struct AgentNoticeTests {
    private let clock = MovingClock()

    private static func parse(_ texts: String..., name: String = "Claude") throws -> AgentNotice {
        let argv = ["notif", "post"] + texts.flatMap { ["--text", $0] }
        return try AgentNotice.parse(IosCommandCall.parse(argv: argv), agentName: name)
    }

    @Test func aNoticeHasTheAgentsNameAndTheTextAsSent() throws {
        #expect(try Self.parse("Locker 14") == AgentNotice(title: "Agent Claude", text: "Locker 14"))
        #expect(try Self.parse(String(repeating: "🔔", count: 240)).text.unicodeScalars.count == 240)
    }

    @Test(arguments: [("Test\u{202E} agent", "Agent Test agent"), ("\u{200B} ", "Agent"), ("A\nB", "Agent AB")])
    func aNameCannotHideOrAddLines(name: String, title: String) throws {
        #expect(try Self.parse("hello", name: name).title == title)
    }

    @Test(arguments: ["", " ", "a\nb", "a\u{202E}b", "a\u{2028}b", String(repeating: "x", count: 241)])
    func aTextIsOneVisibleLineOfUpTo240Characters(text: String) {
        #expect(throws: UsageError("Use --text with one line of up to 240 characters.")) { try Self.parse(text) }
    }

    @Test func theTextIsGivenOnce() {
        #expect(throws: UsageError.self) { try Self.parse() }
        #expect(throws: UsageError.self) { try Self.parse("one", "two") }
    }

    @Test func anAgentPostsThreeAMinuteAndAPhoneTen() throws {
        let quota = AgentNoticeQuota(audit: AuditLog(store: InMemoryAuditStore(), clock: clock), clock: clock)
        for _ in 0..<3 {
            try quota.claim(connectionId: "a")
        }
        #expect(throws: Reasons.fail(.busy, "Too many notifications. Try again in a minute.")) { try quota.claim(connectionId: "a") }
        for index in 0..<7 {
            try quota.claim(connectionId: "other\(index)")
        }
        clock.ms += 59_999
        #expect(throws: CommandFailure.self) { try quota.requireRoom(connectionId: "b") }
        clock.ms += 1
        try quota.claim(connectionId: "a")
    }

    @Test func aPostIOSRefusedDoesNotCount() throws {
        let quota = AgentNoticeQuota(audit: AuditLog(store: InMemoryAuditStore(), clock: clock), clock: clock)
        for _ in 0..<5 {
            try quota.claim(connectionId: "a")
            quota.giveBack(connectionId: "a")
        }
        try quota.requireRoom(connectionId: "a")
    }

    @Test func postsFromBeforeReceptorRestartedStillCount() throws {
        let audit = AuditLog(store: InMemoryAuditStore(), clock: clock)
        for outcome in ["ok", "ok", "ok"] {
            audit.record(actor: "a", action: OwnerAuditAction.notifPost.key, detail: "", outcome: outcome)
        }
        audit.record(actor: "b", action: OwnerAuditAction.notifPost.key, detail: "", outcome: "retry_later")
        let quota = AgentNoticeQuota(audit: audit, clock: clock)

        #expect(throws: CommandFailure.self) { try quota.requireRoom(connectionId: "a") }
        try quota.requireRoom(connectionId: "b")
    }

    @Test func activityNeverHoldsTheText() throws {
        let line = "receptor notif post --text private"
        let call = try IosCommandCall.parse(argv: ["notif", "post", "--text", "private"])

        #expect(CallAudit.buildLine(call, line: line) == "receptor notif post")
        #expect(CallAudit.buildDetail(call, line: line) == "")
        #expect(call.command.auditAction.key == "notif.post")
    }

    @Test func readOnlyRefusesCarefulPostsAndAskMeFirstAsks() throws {
        #expect(IosCommandGate.decideByMode(tier: IosCommand.notifPost.tier, settings: AgentRecord.build(.careful).settings) == .run)
        #expect(IosCommandGate.decideByMode(tier: IosCommand.notifPost.tier, settings: AgentRecord.build(.readOnly).settings) == .refuse(.readOnly))
        #expect(IosCommandGate.decideByMode(tier: IosCommand.notifPost.tier, settings: AgentRecord.build(.askMeFirst).settings) == .ask(.everyStep))
    }
}
