import Foundation

public struct HealthChartLayout: Sendable {
    private static let mostWeekdayTicks = 7
    private static let mostDateTicks = 5
    private static let halfDayMs: Int64 = HealthTimes.msPerDay / 2

    private let summary: HealthSummary
    private let zone: TimeZone
    private let locale: Locale

    public init(_ summary: HealthSummary, zone: TimeZone, locale: Locale) {
        self.summary = summary
        self.zone = zone
        self.locale = locale
    }

    public var startMs: Int64 {
        summary.days.first?.startMs ?? 0
    }

    public var endMs: Int64 {
        summary.days.last.map { $0.day.toRange(in: zone).endMs } ?? 0
    }

    public var isBars: Bool {
        !summary.isDayAverage
    }

    public var tickDays: [HealthSummaryDay] {
        let mostTicks = isWeek ? Self.mostWeekdayTicks : Self.mostDateTicks
        let step = (summary.period.days + mostTicks - 1) / mostTicks
        return summary.days.enumerated().filter { $0.offset % step == step / 2 }.map(\.element)
    }

    public func toMiddleMs(_ day: HealthSummaryDay) -> Int64 {
        day.startMs + Self.halfDayMs
    }

    public func buildTickLabel(middleMs: Int64, isLargeText: Bool) -> String {
        var style = Date.FormatStyle.dateTime.locale(locale)
        style = isWeek ? style.weekday(isLargeText ? .narrow : .abbreviated) : style.day().month(.abbreviated)
        style.timeZone = zone
        return HealthTimes.toDate(middleMs).formatted(style)
    }

    private var isWeek: Bool {
        summary.period == .week
    }
}
