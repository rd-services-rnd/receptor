import Foundation
import Testing
@testable import ReceptorCore

private final class ActivityTestClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var nowValue: Int64 = 1_700_000_000_000

    func nowMs() -> Int64 {
        lock.withLock {
            nowValue += 1000
            return nowValue
        }
    }
}

@Suite("Activity page") struct ActivityPageTests {
    private static func buildLog(count: Int) -> AuditLog {
        let log = AuditLog(store: InMemoryAuditStore(), clock: ActivityTestClock())
        for index in 1...count {
            log.record(actor: "conn\(index)", action: OwnerAuditAction.cmd.key, detail: "receptor status \(index)")
        }
        return log
    }

    @Test("A request with no query reads the newest fifty")
    func defaults() throws {
        #expect(try ActivityPageRequest.parse(query: [:]) == ActivityPageRequest(cursor: .newest, limit: 50))
        #expect(
            try ActivityPageRequest.parse(query: ["before": "12", "limit": "200", "other": "x"])
                == ActivityPageRequest(cursor: .before(seq: 12), limit: 200)
        )
    }

    @Test("Cursors and limits that aren't plain digits in range are refused", arguments: [
        ("0", nil), ("-1", nil), ("1.5", nil), (" 1", nil), ("", nil), ("1234567890123456789", nil), ("+3", nil),
        (nil, "0"), (nil, "201"), (nil, "abc"), (nil, ""), (nil, "-5"), (nil, "1e2"),
    ] as [(String?, String?)])
    func refusals(before: String?, limit: String?) {
        #expect(throws: ActivityPageRequestError.self) {
            try ActivityPageRequest.parse(before: before, limit: limit)
        }
    }

    @Test("A page lists entries newest first and says whether older ones remain")
    func paging() {
        let log = Self.buildLog(count: 5)
        let first = log.readActivityPage(ActivityPageRequest(cursor: .newest, limit: 2))
        #expect(first.entries.map(\.seq) == [5, 4])
        #expect(first.more)
        let older = log.readActivityPage(ActivityPageRequest(cursor: .before(seq: 4), limit: 2))
        #expect(older.entries.map(\.seq) == [3, 2])
        #expect(older.more)
        let last = log.readActivityPage(ActivityPageRequest(cursor: .before(seq: 2), limit: 2))
        #expect(last.entries.map(\.seq) == [1])
        #expect(!last.more)
        let empty = log.readActivityPage(ActivityPageRequest(cursor: .before(seq: 1), limit: 2))
        #expect(empty == ActivityPage(entries: [], more: false))
    }

    @Test("Owner setting changes carry who acted, the detail and the outcome")
    func detailEntry() {
        let entry = AuditEntry(
            seq: 7, ts: 1000, actor: "owner", action: "remote.revoke", detail: "Claude (abc123)",
            outcome: "ok", prev: "", hash: ""
        )
        #expect(SyncedEntry.build(entry).toJson() == [
            "type": .string("detail"), "seq": .int(7), "ts": .int(1000), "action": .string("remote.revoke"),
            "connection": .string("owner"), "detail": .string("Claude (abc123)"), "outcome": .string("ok"),
        ])
    }

    @Test("Other actions carry only their name and time")
    func timeEntry() {
        let entry = AuditEntry(
            seq: 3, ts: 900, actor: "owner", action: "signin.token", detail: "Claude", outcome: "refused",
            prev: "", hash: ""
        )
        #expect(SyncedEntry.build(entry).toJson() == [
            "type": .string("time"), "seq": .int(3), "ts": .int(900), "action": .string("signin.token"),
        ])
    }

    @Test("A command line has its codes hidden")
    func commandEntry() {
        let entry = AuditEntry(
            seq: 4, ts: 950, actor: "abc123", action: "cmd", detail: "receptor sms send Sam 'code 482913'",
            outcome: "ok", prev: "", hash: ""
        )
        #expect(SyncedEntry.build(entry) == .withDetail(
            seq: 4, ts: 950, action: "cmd", connection: "abc123",
            detail: "receptor sms send Sam 'code \(Redact.mark)'", outcome: "ok"
        ))
    }

    @Test("A command line has its codes hidden whatever punctuation touches them", arguments: [
        ("receptor reminders add 'code is:482913'", "receptor reminders add 'code is:\(Redact.mark)'"),
        ("receptor reminders add 'login G-482913'", "receptor reminders add 'login G-\(Redact.mark)'"),
        ("receptor reminders add '482913: login code'", "receptor reminders add '\(Redact.mark): login code'"),
    ])
    func commandEntryPunctuation(line: String, shared: String) {
        let entry = AuditEntry(
            seq: 4, ts: 950, actor: "abc123", action: "cmd", detail: line, outcome: "ok", prev: "", hash: ""
        )
        #expect(SyncedEntry.build(entry) == .withDetail(
            seq: 4, ts: 950, action: "cmd", connection: "abc123", detail: shared, outcome: "ok"
        ))
    }

    @Test("A command that could type on the screen shares only who ran it", arguments: [
        "receptor screen type hunter2", "receptor 'screen' pin 1234", "receptor scr\\een ty\\pe secret",
    ])
    func typedCommand(line: String) {
        let entry = AuditEntry(
            seq: 5, ts: 960, actor: "abc123", action: "cmd", detail: line, outcome: "exit 2", prev: "", hash: ""
        )
        #expect(SyncedEntry.build(entry).toJson() == [
            "type": .string("connection"), "seq": .int(5), "ts": .int(960), "action": .string("cmd"),
            "connection": .string("abc123"),
        ])
    }

    @Test("The page's JSON has the entries and the more flag")
    func pageJson() throws {
        let page = Self.buildLog(count: 1).readActivityPage(ActivityPageRequest(cursor: .newest, limit: 50))
        let text = String(decoding: try JsonValue.object(page.toJson()).toJsonData(), as: UTF8.self)
        #expect(text == """
        {"entries":[{"action":"cmd","connection":"conn1","detail":"receptor status 1","outcome":"ok",\
        "seq":1,"ts":1700000001000,"type":"detail"}],"more":false}
        """)
    }
}
