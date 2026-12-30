import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health daily totals") struct HealthDailyTests {
    private let source = FakeHealthReading()

    private func rows(_ argv: [String], zone: TimeZone = HealthFixtures.melbourne, nowMs: Int64 = HealthFixtures.nowMs) async throws -> [HealthRow] {
        let reads = HealthReads(source: source, time: HealthFixtures.times(zone, nowMs: nowMs), ownerName: "Alex")
        return try await reads.buildReply(try IosCommandCall.parse(argv: ["health", "daily"] + argv), limit: 50).rows
    }

    @Test("The default is seven local days ending today, asked for in the phone's zone")
    func defaultDays() async throws {
        source.totals[.steps] = [HealthFixtures.sum("2026-12-20T13:00:00Z", 812)]
        let days = try await rows(["steps"])
        #expect(days.map { $0.find("date") } == (16...22).map { .string("2026-12-\($0)") })
        #expect(days[5].fields == [
            HealthField(key: "date", value: .string("2026-12-21")),
            HealthField(key: "value", value: .double(812)),
            HealthField(key: "unit", value: .string("steps")),
            HealthField(key: "sources", value: .array([.string("watch")])),
        ])
        #expect(days[0].find("value") == .null)
        #expect(source.ranges == [HealthRange(
            startMs: HealthFixtures.getMs("2026-12-15T13:00:00Z"),
            endMs: HealthFixtures.getMs("2026-12-22T13:00:00Z")
        )])
    }

    @Test("Heart rate gives average, lowest and highest")
    func spread() async throws {
        source.totals[.heartRate] = [HealthDayTotal(
            dayStartMs: HealthFixtures.getMs("2026-12-21T13:00:00Z"), sum: nil, average: 71.238, minimum: 48, maximum: 161, sources: ["watch"]
        )]
        let today = try #require(try await rows(["heart_rate"]).last)
        #expect(today.find("avg") == .double(71.24))
        #expect(today.find("min") == .double(48))
        #expect(today.find("max") == .double(161))
        #expect(today.find("unit") == .string("bpm"))
    }

    @Test("Total energy is active plus resting, and unknown when either is missing")
    func totalEnergy() async throws {
        source.totals[.activeEnergy] = [
            HealthFixtures.sum("2026-12-20T13:00:00Z", 500), HealthFixtures.sum("2026-12-21T13:00:00Z", 300, sources: ["app"]),
        ]
        source.totals[.restingEnergy] = [HealthFixtures.sum("2026-12-21T13:00:00Z", 1600)]
        let days = try await rows(["total_calories", "--since", "2026-12-21"])
        #expect(days[0].find("value") == .null)
        #expect(days[0].find("active") == .double(500))
        #expect(days[1].find("value") == .double(1900))
        #expect(days[1].find("sources") == .array([.string("app"), .string("watch")]))
    }

    @Test("Sleep is split at local midnight, counts overlaps once and leaves out time in bed and awake")
    func sleepAtMidnight() async throws {
        source.records = [
            HealthFixtures.sleep(.inBed, "2026-12-20T10:00:00Z", "2026-12-20T21:00:00Z"),
            HealthFixtures.sleep(.core, "2026-12-20T11:00:00Z", "2026-12-20T15:00:00Z"),
            HealthFixtures.sleep(.asleep, "2026-12-20T12:00:00Z", "2026-12-20T16:00:00Z", source: "app"),
            HealthFixtures.sleep(.awake, "2026-12-20T16:00:00Z", "2026-12-20T17:00:00Z"),
            HealthFixtures.sleep(.rem, "2026-12-20T17:00:00Z", "2026-12-20T18:30:00Z"),
        ]
        let days = try await rows(["sleep", "--since", "2026-12-20", "--until", "2026-12-21"])
        #expect(days.map { $0.find("value") } == [.double(2), .double(4.5)])
        #expect(days[1].find("sources") == .array([.string("app"), .string("watch")]))
        #expect(days[0].find("unit") == .string("h"))
    }

    @Test("Days keep their real length when the clocks change", arguments: [
        ("2026-10-04", "2026-10-03T14:00:00Z", "2026-10-04T13:00:00Z", 23.0),
        ("2026-04-05", "2026-04-04T13:00:00Z", "2026-04-05T14:00:00Z", 25.0),
    ])
    func clockChanges(day: String, start: String, end: String, hours: Double) async throws {
        source.records = [HealthFixtures.sleep(.asleep, "2026-01-01T00:00:00Z", "2026-12-01T00:00:00Z")]
        let days = try await rows(["sleep", "--since", day, "--until", day])
        #expect(days.map { $0.find("value") } == [.double(hours)])
        #expect(source.ranges == [HealthRange(startMs: HealthFixtures.getMs(start), endMs: HealthFixtures.getMs(end))])
    }

    @Test("The same moment falls on each zone's own day", arguments: [
        ("Australia/Melbourne", "2026-12-22"), ("America/Los_Angeles", "2026-12-21"), ("Pacific/Kiritimati", "2026-12-22"),
    ])
    func zones(zone: String, today: String) async throws {
        source.records = [HealthFixtures.sleep(.asleep, "2026-12-01T00:00:00Z", "2026-12-22T01:00:00Z")]
        let days = try await rows(["sleep"], zone: try #require(TimeZone(identifier: zone)))
        #expect(days.last?.find("date") == .string(today))
        #expect(days.count == 7)
    }

    @Test("Types without daily totals are refused", arguments: ["weigth", "height"])
    func unknown(name: String) async throws {
        let error = try #require(await #expect(throws: UsageError.self) { try await rows([name]) })
        #expect(error.message.hasPrefix("no daily totals for '\(name)'; use steps, distance, floors"))
    }

    @Test func theNotesSayWhatAnAverageShouldLeaveOut() throws {
        let days = try (16...18).map { try #require(CalendarDay.find(year: 2026, month: 6, day: $0)) }
        let build = { (values: [Double?]) in zip(days, values).map { HealthDay(day: $0, value: $1, sources: []) } }
        let earlier = (1...3).map { HealthDay(day: days[0].adding(days: -$0), value: 9_000, sources: []) }
        #expect(HealthNotes.listAverageNotes(earlier, today: days[2]).isEmpty)
        #expect(HealthNotes.listAverageNotes(build([nil, nil, nil]), today: days[2]).isEmpty)
        #expect(HealthNotes.listAverageNotes(build([9_000, nil, 400]) + earlier, today: days[2]) == [
            "Today isn't over, so leave it out of an average.",
            "A day with no value has no record. That isn't zero, so leave it out of an average.",
        ])
        #expect(HealthNotes.listAverageNotes(build([9_000, 9_000, 400]), today: days[2]).last
            == "Fewer than 3 complete days, so there isn't enough yet for an average.")
    }
}
