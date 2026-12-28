import Foundation
import Testing
@testable import Receptor

@MainActor
struct PausedLineTests {
    private func build(daysAgo: Int) throws -> (line: String, pausedAt: Date) {
        let now = try #require(Calendar.current.date(bySettingHour: 12, minute: 30, second: 0, of: Date(timeIntervalSince1970: 1_798_000_000)))
        let pausedAt = try #require(Calendar.current.date(byAdding: .day, value: -daysAgo, to: now))
        return (StateHeader.buildPausedLine(atMs: toMs(pausedAt), nowMs: toMs(now)), pausedAt)
    }

    private func toMs(_ date: Date) -> Int64 {
        Int64(date.timeIntervalSince1970 * TimeText.millisecondsPerSecond)
    }

    @Test func aPauseFromTodayShowsOnlyTheTime() throws {
        let paused = try build(daysAgo: 0)
        #expect(paused.line == "You paused access at \(TimeText.buildClock(toMs(paused.pausedAt))).")
    }

    @Test func aPauseFromYesterdaySaysSo() throws {
        let paused = try build(daysAgo: 1)
        #expect(paused.line == "You paused access yesterday at \(TimeText.buildClock(toMs(paused.pausedAt))).")
    }

    @Test func anOlderPauseNamesItsDay() throws {
        let thisWeek = try build(daysAgo: 3)
        #expect(thisWeek.line == "You paused access on \(thisWeek.pausedAt.formatted(.dateTime.weekday(.wide))) at \(TimeText.buildClock(toMs(thisWeek.pausedAt))).")
        let older = try build(daysAgo: 30)
        #expect(older.line == "You paused access on \(TimeText.buildDay(toMs(older.pausedAt))) at \(TimeText.buildClock(toMs(older.pausedAt))).")
    }
}
