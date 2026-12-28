import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health summary sleep") struct HealthSummarySleepTests {
    private static let mondayNight = HealthFixtures.sleep(.core, "2026-12-20T12:00:00Z", "2026-12-20T19:30:00Z")

    private let source = FakeHealthReading()

    private func summary(
        _ type: HealthType = .sleep,
        now: String = "2026-12-22T01:00:00Z",
        sharedFrom: String? = nil
    ) async throws -> HealthSummary? {
        try await HealthSummaries(source: source, time: HealthFixtures.times(nowMs: HealthFixtures.getMs(now)))
            .find(type, period: .week, sharedFromMs: sharedFrom.map(HealthFixtures.getMs))
    }

    @Test("A night across midnight counts whole, on the day the owner wakes up")
    func wholeNight() async throws {
        source.records = [Self.mondayNight]
        let found = try #require(try await summary())
        #expect(found.days.map(\.value) == [nil, nil, nil, nil, nil, nil, 7.5])
        #expect(found.average == 7.5)
        #expect(found.daysRecorded == 1)
        #expect(found.days.last?.startMs == HealthFixtures.toStartMs("2026-12-21"))
    }

    @Test("Daily totals still split the same night at midnight")
    func dailyTotals() async throws {
        source.records = [Self.mondayNight]
        let reads = HealthReads(source: source, time: HealthFixtures.times(), ownerName: HealthFixtures.ownerName)
        let call = try IosCommandCall.parse(argv: ["health", "daily", "sleep", "--since", "2026-12-20", "--until", "2026-12-21"])
        #expect(try await reads.buildReply(call, limit: 50).rows.map(HealthFixtures.toLine) == [
            #"{"date":"2026-12-20","value":1.0,"unit":"h","sources":["watch"]}"#,
            #"{"date":"2026-12-21","value":6.5,"unit":"h","sources":["watch"]}"#,
        ])
        #expect(source.ranges == [
            HealthRange(startMs: HealthFixtures.toStartMs("2026-12-20"), endMs: HealthFixtures.toStartMs("2026-12-22")),
        ])
    }

    @Test("An afternoon nap counts on its own day, with the night before it")
    func nap() async throws {
        source.records = [
            HealthFixtures.sleep(.asleep, "2026-12-18T13:00:00Z", "2026-12-18T20:00:00Z"),
            HealthFixtures.sleep(.asleep, "2026-12-19T03:00:00Z", "2026-12-19T04:00:00Z"),
        ]
        #expect(try await summary()?.days.map(\.value) == [nil, nil, nil, nil, 8, nil, nil])
    }

    @Test("Sleep that starts before 6 pm splits there")
    func earlyNight() async throws {
        source.records = [HealthFixtures.sleep(.asleep, "2026-12-18T06:00:00Z", "2026-12-18T15:00:00Z")]
        #expect(try await summary()?.days.map(\.value) == [nil, nil, nil, 1, 8, nil, nil])
    }

    @Test("Overlapping sources count once, and time in bed or awake isn't counted")
    func overlaps() async throws {
        source.records = [
            HealthFixtures.sleep(.inBed, "2026-12-20T10:00:00Z", "2026-12-20T21:00:00Z"),
            HealthFixtures.sleep(.core, "2026-12-20T11:00:00Z", "2026-12-20T15:00:00Z"),
            HealthFixtures.sleep(.asleep, "2026-12-20T12:00:00Z", "2026-12-20T16:00:00Z", source: "app"),
            HealthFixtures.sleep(.awake, "2026-12-20T16:00:00Z", "2026-12-20T17:00:00Z"),
            HealthFixtures.sleep(.rem, "2026-12-20T17:00:00Z", "2026-12-20T18:30:00Z"),
        ]
        #expect(try await summary()?.days.map(\.value) == [nil, nil, nil, nil, nil, nil, 6.5])
    }

    @Test("The night before each period's first day counts, and tonight's doesn't")
    func edges() async throws {
        source.records = [
            HealthFixtures.sleep(.asleep, "2026-12-07T12:00:00Z", "2026-12-07T18:00:00Z"),
            HealthFixtures.sleep(.asleep, "2026-12-14T12:00:00Z", "2026-12-14T20:00:00Z"),
            HealthFixtures.sleep(.asleep, "2026-12-21T12:00:00Z", "2026-12-21T20:00:00Z"),
        ]
        let found = try #require(try await summary())
        #expect(found.days.map(\.value) == [8, nil, nil, nil, nil, nil, nil])
        #expect(found.earlier == .average(6, daysRecorded: 1))
        #expect(source.ranges == [
            HealthRange(startMs: HealthFixtures.getMs("2026-12-07T07:00:00Z"), endMs: HealthFixtures.getMs("2026-12-21T07:00:00Z")),
        ])
    }

    @Test("A night when the clocks change counts its real length, and 6 pm stays 6 pm", arguments: [
        ("2026-10-07T01:00:00Z", "2026-10-03T12:00:00Z", "2026-10-03T20:00:00Z", "2026-10-04T06:00:00Z", 8.0),
        ("2026-04-08T01:00:00Z", "2026-04-04T11:00:00Z", "2026-04-04T21:00:00Z", "2026-04-05T07:00:00Z", 10.0),
    ])
    func clockChanges(now: String, asleep: String, awake: String, fivePm: String, hours: Double) async throws {
        let fivePmMs = HealthFixtures.getMs(fivePm)
        source.records = [
            HealthFixtures.sleep(.asleep, asleep, awake),
            HealthRecord(startMs: fivePmMs, endMs: fivePmMs + 3 * 3_600_000, source: "watch", body: .sleep(.asleep)),
        ]
        #expect(try await summary(now: now)?.days.map(\.value) == [nil, nil, nil, nil, hours + 1, 2, nil])
    }

    @Test("A night iOS shares only part of is left out")
    func partlyShared() async throws {
        source.records = [
            HealthFixtures.sleep(.asleep, "2026-12-16T11:00:00Z", "2026-12-16T19:00:00Z"),
            HealthFixtures.sleep(.asleep, "2026-12-17T12:00:00Z", "2026-12-17T19:00:00Z"),
        ]
        let found = try #require(try await summary(sharedFrom: "2026-12-16T11:00:00Z"))
        #expect(found.days.map(\.value) == [nil, nil, nil, 7, nil, nil, nil])
        #expect(found.earlier == .notShared(from: "2026-12-16"))
        #expect(try await summary(sharedFrom: "2026-12-16T07:00:00Z")?.days.map(\.value) == [nil, nil, 8, 7, nil, nil, nil])
    }

    @Test("The earlier days need the evening before them, so sharing from midnight isn't enough for sleep")
    func sharedFromMidnight() async throws {
        source.records = [HealthFixtures.sleep(.asleep, "2026-12-09T12:00:00Z", "2026-12-09T20:00:00Z"), Self.mondayNight]
        source.totals[.steps] = [HealthFixtures.dayTotal("2026-12-10", 300), HealthFixtures.dayTotal("2026-12-17", 400)]
        let midnight = "2026-12-07T13:00:00Z"
        #expect(try await summary(sharedFrom: midnight)?.earlier == .notShared(from: "2026-12-08"))
        #expect(try await summary(.steps, sharedFrom: midnight)?.earlier == .average(300, daysRecorded: 1))
        #expect(try await summary(sharedFrom: "2026-12-07T07:00:00Z")?.earlier == .average(8, daysRecorded: 1))
    }
}
