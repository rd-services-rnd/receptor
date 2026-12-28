import Foundation

public struct HealthSummaries: Sendable {
    public static let types = HealthType.allCases.filter { $0.daily != nil }

    private static let sleepDay = HealthSleepDay.eveningToEvening

    let source: any HealthReading
    let time: HealthTimes

    public init(source: any HealthReading, time: HealthTimes) {
        self.source = source
        self.time = time
    }

    public func find(_ type: HealthType, period: HealthPeriod, sharedFromMs: Int64?) async throws -> HealthSummary? {
        guard let measure = type.daily else {
            return nil
        }
        let span = HealthPeriodDays.build(period, today: time.today)
        let listed = try await HealthDays(source: source, zone: time.zone, sleepDay: Self.sleepDay)
            .list(measure, first: span.previousFirst, last: span.last)
        let days = listed.map { toSummaryDay($0, isShared: isShared($0.day, measure: measure, sharedFromMs: sharedFromMs)) }
        let current = Array(days.suffix(period.days))
        guard let average = Self.findAverage(current, type: type) else {
            return nil
        }
        return HealthSummary(
            type: type,
            period: period,
            days: current,
            average: average,
            earlier: buildEarlier(Array(days.prefix(period.days)), type: type, measure: measure, sharedFromMs: sharedFromMs)
        )
    }

    private func toSummaryDay(_ day: HealthDay, isShared: Bool) -> HealthSummaryDay {
        HealthSummaryDay(day: day.day, startMs: day.day.toRange(in: time.zone).startMs, value: isShared ? day.value : nil)
    }

    private func isShared(_ day: CalendarDay, measure: HealthDailyMeasure, sharedFromMs: Int64?) -> Bool {
        guard let sharedFromMs else {
            return true
        }
        let counted = measure == .sleep ? Self.sleepDay.toRange(day, in: time.zone) : day.toRange(in: time.zone)
        return counted.startMs >= sharedFromMs
    }

    private func buildEarlier(
        _ days: [HealthSummaryDay],
        type: HealthType,
        measure: HealthDailyMeasure,
        sharedFromMs: Int64?
    ) -> HealthEarlier {
        if let sharedFromMs, let first = days.first, !isShared(first.day, measure: measure, sharedFromMs: sharedFromMs) {
            return .notShared(from: CalendarDay.build(HealthTimes.toDate(sharedFromMs), zone: time.zone).text)
        }
        guard let average = Self.findAverage(days, type: type) else {
            return .noData
        }
        return .average(average, daysRecorded: days.count { $0.value != nil })
    }

    private static func findAverage(_ days: [HealthSummaryDay], type: HealthType) -> Double? {
        let values = days.compactMap(\.value)
        return values.isEmpty ? nil : type.roundFigure(values.reduce(0, +) / Double(values.count))
    }
}
