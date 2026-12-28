import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct ActivityDayTests {
    private func buildEntry(seq: Int64, at date: Date) -> AuditEntry {
        AuditEntry(
            seq: seq,
            ts: Int64(date.timeIntervalSince1970 * TimeText.millisecondsPerSecond),
            actor: "c1",
            action: OwnerAuditAction.cmd.key,
            detail: "",
            outcome: AuditLog.okOutcome,
            prev: "",
            hash: ""
        )
    }

    @Test func entriesAreGroupedUnderTheNameOfTheirDayNewestFirst() throws {
        let now = try #require(Calendar.current.date(bySettingHour: 12, minute: 30, second: 0, of: Date(timeIntervalSince1970: 1_798_000_000)))
        let yesterday = try #require(Calendar.current.date(byAdding: .day, value: -1, to: now))
        let entries = [buildEntry(seq: 1, at: yesterday), buildEntry(seq: 2, at: now), buildEntry(seq: 3, at: now)]
        let days = ActivityDay.build(entries, now: now)
        #expect(days.map(\.title) == ["Today", "Yesterday"])
        #expect(days.map { $0.entries.map(\.seq) } == [[3, 2], [1]])
    }
}
