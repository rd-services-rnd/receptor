import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health chart") struct HealthChartTests {
    private static let locale = Locale(identifier: "en_AU")
    private let source = FakeHealthReading()

    private func layout(_ type: HealthType, period: HealthPeriod) async throws -> (summary: HealthSummary, layout: HealthChartLayout) {
        source.totals[.steps] = [HealthFixtures.dayTotal("2026-12-20", 900)]
        source.totals[.weight] = [HealthFixtures.average(at: "2026-12-20", 80)]
        let summaries = HealthSummaries(source: source, time: HealthFixtures.times())
        let summary = try #require(try await summaries.find(type, period: period, sharedFromMs: nil))
        return (summary, HealthChartLayout(summary, zone: HealthFixtures.melbourne, locale: Self.locale))
    }

    @Test("The days shown are the whole period, with few enough day labels to fit", arguments: [
        (HealthPeriod.week, 7, "Tue"), (.month, 5, "25 Nov"), (.quarter, 5, "2 Oct"),
    ])
    func ticks(period: HealthPeriod, count: Int, first: String) async throws {
        let (summary, layout) = try await layout(.steps, period: period)
        #expect(layout.startMs == summary.days.first?.startMs)
        #expect(layout.endMs == HealthFixtures.toStartMs("2026-12-22"))
        #expect(layout.tickDays.count == count)
        let middleMs = layout.toMiddleMs(try #require(layout.tickDays.first))
        #expect(layout.buildTickLabel(middleMs: middleMs, isLargeText: false).hasPrefix(first))
    }

    @Test("Large text gets the shortest weekday")
    func largeText() async throws {
        let summary = try await layout(.steps, period: .week).summary
        let british = HealthChartLayout(summary, zone: HealthFixtures.melbourne, locale: Locale(identifier: "en_GB"))
        #expect(british.tickDays.map { british.buildTickLabel(middleMs: british.toMiddleMs($0), isLargeText: true) } == ["T", "W", "T", "F", "S", "S", "M"])
    }

    @Test("Totals are bars and averages are a line")
    func shape() async throws {
        #expect(try await layout(.steps, period: .week).layout.isBars)
        #expect(!(try await layout(.weight, period: .week).layout.isBars))
    }

    @Test("A picture with no green series is blank")
    func pixels() {
        let white = [UInt8](repeating: 255, count: 4000)
        let grey: [UInt8] = (0..<1000).flatMap { _ in [94, 94, 94, 255] as [UInt8] }
        let green: [UInt8] = (0..<100).flatMap { _ in [27, 127, 75, 255] as [UInt8] }
        #expect(!HealthChartPixels.hasSeries([]))
        #expect(!HealthChartPixels.hasSeries(white))
        #expect(!HealthChartPixels.hasSeries(grey + white))
        #expect(!HealthChartPixels.hasSeries(white + green.prefix(40)))
        #expect(HealthChartPixels.hasSeries(white + green + white))
    }

    @Test("Home's line has steps and sleep, one of them, or says there is nothing")
    func week() async throws {
        let steps = try await layout(.steps, period: .week).summary
        let sleep = HealthSummary(type: .sleep, period: .week, days: steps.days, average: 7.2, earlier: .noData)
        #expect(HealthWeekText.build([sleep, steps], locale: Self.locale) == "900 steps and 7 h 12 min of sleep a day")
        #expect(HealthWeekText.build([steps], locale: Self.locale) == "900 steps a day")
        #expect(HealthWeekText.build([sleep], locale: Self.locale) == "7 h 12 min of sleep a day")
        #expect(HealthWeekText.build([], locale: Self.locale) == "No steps or sleep to show")
    }
}
