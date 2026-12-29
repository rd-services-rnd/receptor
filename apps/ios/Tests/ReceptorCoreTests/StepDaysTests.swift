import Foundation
import Testing
@testable import ReceptorCore

@Suite struct StepDaysTests {
    private static let hourMs: Int64 = 3_600_000

    private static func list(_ now: String, zone: String, days: Int = 7) throws -> [StepDay] {
        let zone = try #require(TimeZone(identifier: zone))
        let nowMs = try CommandTime(nowMs: 0, timeZone: zone).parse(now, option: "now", direction: .past)
        return StepDays.listComplete(days, nowMs: nowMs, zone: zone)
    }

    @Test func onlyWholeDaysIosStillKeepsAreListed() throws {
        #expect(try Self.list("2026-12-29T15:00", zone: "Australia/Sydney").map(\.date) == [
            "2026-12-23", "2026-12-24", "2026-12-25", "2026-12-26", "2026-12-27", "2026-12-28",
        ])
        #expect(try Self.list("2026-12-29", zone: "Australia/Sydney").count == 7)
        #expect(try Self.list("2026-12-29T15:00", zone: "Australia/Sydney", days: 2).map(\.date) == ["2026-12-27", "2026-12-28"])
    }

    @Test func aDayTheClocksChangeKeepsItsRealLength() throws {
        let forward = try #require(try Self.list("2026-10-06T09:00", zone: "Australia/Sydney").first { $0.date == "2026-10-04" })
        let back = try #require(try Self.list("2026-04-07T09:00", zone: "Australia/Sydney").first { $0.date == "2026-04-05" })
        #expect(forward.endMs - forward.startMs == 23 * Self.hourMs)
        #expect(back.endMs - back.startMs == 25 * Self.hourMs)
    }

    @Test func daysFollowOnWithoutAGap() throws {
        let days = try Self.list("2026-10-08T09:00", zone: "Australia/Sydney")
        #expect(zip(days, days.dropFirst()).allSatisfy { $0.endMs == $1.startMs })
    }

    @Test func anAverageNeedsThreeDays() {
        #expect(StepDays.listNotes(counted: 3) == [StepDays.sourceNote])
        #expect(StepDays.listNotes(counted: 2).count == 2)
        #expect(StepDays.sourceNote.contains("only a watch"))
    }
}
