import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health summary") struct HealthSummaryTests {
    private let source = FakeHealthReading()

    private func summary(_ type: HealthType, period: HealthPeriod = .week, sharedFromMs: Int64? = nil) async throws -> HealthSummary? {
        try await HealthSummaries(source: source, time: HealthFixtures.times()).find(type, period: period, sharedFromMs: sharedFromMs)
    }

    @Test("Each period is complete days ending yesterday, and the same length before it", arguments: [
        (HealthPeriod.week, "2026-12-15", "2026-12-08"), (.month, "2026-11-22", "2026-10-23"), (.quarter, "2026-09-23", "2026-06-25"),
    ])
    func periods(period: HealthPeriod, first: String, previousFirst: String) async throws {
        source.totals[.steps] = [HealthFixtures.dayTotal("2026-12-21", 100)]
        let found = try #require(try await summary(.steps, period: period))
        #expect(found.days.count == period.days)
        #expect(found.days.first?.day.text == first)
        #expect(found.days.last?.day.text == "2026-12-21")
        #expect(source.ranges.map(\.startMs) == [HealthFixtures.toStartMs(previousFirst)])
        #expect(source.ranges.map(\.endMs) == [HealthFixtures.toStartMs("2026-12-22")])
    }

    @Test("Today never counts, even when it already has data")
    func today() async throws {
        source.totals[.steps] = [HealthFixtures.dayTotal("2026-12-22", 9000)]
        #expect(try await summary(.steps) == nil)
        source.totals[.steps]?.append(HealthFixtures.dayTotal("2026-12-21", 100))
        #expect(try await summary(.steps)?.average == 100)
    }

    @Test("A day without data is unknown and isn't in the average, but a recorded zero is")
    func missingDays() async throws {
        source.totals[.steps] = [
            HealthFixtures.dayTotal("2026-12-15", 1000), HealthFixtures.dayTotal("2026-12-17", 0), HealthFixtures.dayTotal("2026-12-20", 2000),
            HealthFixtures.dayTotal("2026-12-10", 600), HealthFixtures.dayTotal("2026-12-14", 800),
        ]
        let found = try #require(try await summary(.steps))
        #expect(found.average == 1000)
        #expect(found.daysRecorded == 3)
        #expect(found.earlier == .average(700, daysRecorded: 2))
        #expect(found.change == 300)
        #expect(found.highest?.day.text == "2026-12-20")
        #expect(found.lowest?.day.text == "2026-12-17")
        #expect(found.days.map(\.value) == [1000, nil, 0, nil, nil, 2000, nil])
        #expect(found.listRuns().map { $0.map(\.value) } == [[1000], [0], [2000]])
    }

    @Test("One recorded day has no highest or lowest")
    func singleDay() async throws {
        source.totals[.steps] = [HealthFixtures.dayTotal("2026-12-18", 500)]
        let found = try #require(try await summary(.steps))
        #expect(found.highest == nil)
        #expect(found.lowest == nil)
        #expect(found.earlier == .noData)
        #expect(found.previousDaysRecorded == 0)
        #expect(found.change == nil)
    }

    @Test("Limited history makes the change unknown, and leaves out the day iOS shares only part of")
    func limitedHistory() async throws {
        source.totals[.steps] = [
            HealthFixtures.dayTotal("2026-12-12", 50), HealthFixtures.dayTotal("2026-12-16", 10), HealthFixtures.dayTotal("2026-12-17", 400),
        ]
        let sharedFromMs = HealthFixtures.getMs("2026-12-16T03:00:00Z")
        let found = try #require(try await summary(.steps, sharedFromMs: sharedFromMs))
        #expect(found.average == 400)
        #expect(found.earlier == .notShared(from: "2026-12-16"))
        #expect(found.previousDaysRecorded == nil)
        #expect(found.change == nil)
    }

    @Test("History shared from before both periods changes nothing")
    func fullHistory() async throws {
        source.totals[.steps] = [HealthFixtures.dayTotal("2026-12-08", 300), HealthFixtures.dayTotal("2026-12-17", 400)]
        let found = try #require(try await summary(.steps, sharedFromMs: HealthFixtures.toStartMs("2026-12-08")))
        #expect(found.earlier == .average(300, daysRecorded: 1))
    }

    @Test("Heart rate averages the days, so a day with many readings doesn't count for more")
    func heartRate() async throws {
        source.totals[.heartRate] = [
            HealthDayTotal(dayStartMs: HealthFixtures.toStartMs("2026-12-20"), sum: nil, average: 60.2, minimum: 40, maximum: 190, sources: []),
            HealthDayTotal(dayStartMs: HealthFixtures.toStartMs("2026-12-21"), sum: nil, average: 80.4, minimum: 50, maximum: 120, sources: []),
        ]
        let found = try #require(try await summary(.heartRate))
        #expect(found.average == 70)
        #expect(found.isDayAverage)
        #expect(found.highest?.value == 80.4)
    }

    @Test("The change is the difference between the two figures shown")
    func changeMatchesFigures() async throws {
        source.totals[.weight] = [HealthFixtures.average(at: "2026-12-12", 80.449), HealthFixtures.average(at: "2026-12-20", 80.151)]
        let found = try #require(try await summary(.weight))
        #expect(found.average == 80.2)
        #expect(found.previousAverage == 80.4)
        #expect(found.change == -0.2)
    }

    @Test("Days follow the clock when it changes")
    func clockChange() async throws {
        source.records = [HealthFixtures.sleep(.asleep, "2026-09-01T00:00:00Z", "2026-10-08T00:00:00Z")]
        let time = HealthFixtures.times(nowMs: HealthFixtures.getMs("2026-10-07T01:00:00Z"))
        let found = try #require(try await HealthSummaries(source: source, time: time).find(.sleep, period: .week, sharedFromMs: nil))
        #expect(found.days.map(\.value) == [24, 24, 24, 24, 23, 24, 24] as [Double?])
        #expect(found.lowest?.day.text == "2026-10-04")
    }

    @Test("Height has no daily values, so it has no summary")
    func height() async throws {
        #expect(try await summary(.height) == nil)
        #expect(!HealthSummaries.types.contains(.height))
        #expect(HealthSummaries.types.count == HealthType.allCases.count - 8)
    }
}
