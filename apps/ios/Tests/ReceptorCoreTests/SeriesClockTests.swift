import Foundation
import Testing
@testable import ReceptorCore

struct SeriesClockTests {
    struct Move: Sendable, CustomTestStringConvertible {
        let from: String
        let until: String
        let start: String
        let end: String
        let newStart: String
        let newEnd: String

        var testDescription: String { "\(from) to \(until), moved to \(start) to \(end)" }
    }

    static let moves = [
        Move(from: "07-03T22:00", until: "07-04T00:00", start: "20:00", end: "22:00", newStart: "07-03T20:00", newEnd: "07-03T22:00"),
        Move(from: "07-03T21:00", until: "07-03T22:00", start: "23:00", end: "01:00", newStart: "07-03T23:00", newEnd: "07-04T01:00"),
        Move(from: "07-03T22:00", until: "07-04T02:00", start: "23:00", end: "03:00", newStart: "07-03T23:00", newEnd: "07-04T03:00"),
        Move(from: "07-03T09:00", until: "07-04T09:00", start: "10:00", end: "10:00", newStart: "07-03T10:00", newEnd: "07-04T10:00"),
        Move(from: "07-03T09:00", until: "07-04T09:00", start: "09:00", end: "17:00", newStart: "07-03T09:00", newEnd: "07-03T17:00"),
        Move(from: "07-03T18:00", until: "07-05T15:00", start: "19:00", end: "16:00", newStart: "07-03T19:00", newEnd: "07-05T16:00"),
        Move(from: "07-31T21:00", until: "07-31T22:00", start: "23:00", end: "01:00", newStart: "07-31T23:00", newEnd: "08-01T01:00"),
    ]

    private static func ms(_ time: String) -> Int64 {
        ChangeFixtures.ms("2026-\(time):00+10:00")
    }

    private func edit(from: String, until: String, start: String, end: String) throws -> Edited<EventTiming> {
        let first = EventTiming(
            startMs: Self.ms(from),
            endMs: Self.ms(until),
            isAllDay: false,
            timeZoneId: ChangeFixtures.melbourne.identifier
        )
        let call = try IosCommandCall.parse(argv: ["calendar", "edit", "e1", "--series", "--start", start, "--end", end])
        return try EventTiming.parseSeriesEdit(call.args, first: first, phoneZone: ChangeFixtures.melbourne)
    }

    @Test(arguments: moves)
    func aSeriesEndsOnTheDayItsNewTimesMean(move: Move) throws {
        let edited = try edit(from: move.from, until: move.until, start: move.start, end: move.end)
        #expect(edited == .set(EventTiming(
            startMs: Self.ms(move.newStart),
            endMs: Self.ms(move.newEnd),
            isAllDay: false,
            timeZoneId: ChangeFixtures.melbourne.identifier
        )))
    }

    @Test func aShortSeriesNeedsAnEndThatDiffersFromItsStart() {
        #expect(throws: UsageError.self) { _ = try edit(from: "07-03T22:00", until: "07-04T00:00", start: "20:00", end: "20:00") }
    }

    @Test func aSeriesTimeThatHappensTwicePointsToOneEvent() throws {
        #expect(try findClockChangeRefusal("--series", "--start", "02:30", "--end", "04:00")
            == "--start happens twice when the clocks change in Australia/Melbourne. Use --occurrence to change one event instead")
        #expect(try findClockChangeRefusal("--series", "--start", "01:00", "--end", "02:30")
            == "--end happens twice when the clocks change in Australia/Melbourne. Use --occurrence to change one event instead")
    }

    @Test(arguments: [
        ("Australia/Melbourne", "2026-04-05T02:30", "2026-04-05T04:00", "+11:00"),
        ("Europe/London", "2026-10-25T01:30", "2026-10-25T04:00", "+01:00"),
        ("Atlantic/Azores", "2026-10-25T00:30", "2026-10-25T04:00", "+00:00"),
        ("America/St_Johns", "2026-11-01T01:30", "2026-11-01T04:00", "-02:30"),
    ])
    func aSingleTimeThatHappensTwiceSuggestsAnOffsetThatWorks(zone: String, start: String, end: String, offset: String) throws {
        #expect(try findClockChangeRefusal(repeats: nil, "--tz", zone, "--start", start, "--end", end)
            == "--start happens twice when the clocks change in \(zone). Add an offset such as \(offset)")
        let zoned = try IosCommandCall.parse(argv: ["calendar", "edit", "e1", "--tz", zone, "--start", start + offset, "--end", end])
        let store = FakeEventStore(ChangeFixtures.event())
        #expect(throws: Never.self) { _ = try EventChanges(store: store, time: ChangeFixtures.time).prepare(zoned) }
    }

    private func findClockChangeRefusal(repeats: RepeatRule? = ChangeFixtures.weekly, _ options: String...) throws -> String? {
        let timing = EventTiming(
            startMs: ChangeFixtures.ms("2026-04-05T09:00:00+10:00"),
            endMs: ChangeFixtures.ms("2026-04-05T09:30:00+10:00"),
            isAllDay: false,
            timeZoneId: ChangeFixtures.melbourne.identifier
        )
        let store = FakeEventStore(ChangeFixtures.event(timing: timing, repeats: repeats))
        let call = try IosCommandCall.parse(argv: ["calendar", "edit", "e1"] + options)
        return #expect(throws: UsageError.self) {
            _ = try EventChanges(store: store, time: ChangeFixtures.time).prepare(call)
        }?.message
    }
}
