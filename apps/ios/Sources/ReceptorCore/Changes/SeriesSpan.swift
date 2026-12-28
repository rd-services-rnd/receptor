import Foundation

public struct SeriesSpan: Sendable, Equatable {
    public static let longYearSeconds: TimeInterval = 366 * 86_400
    private static let yearsAhead: TimeInterval = 20
    private static let windowYears: TimeInterval = 3

    public let start: Date
    public let end: Date

    public static func build(firstStart: Date, lastEnd: Date?, now: Date, zone: TimeZone) -> SeriesSpan {
        let horizon = max(now, firstStart).addingTimeInterval(yearsAhead * longYearSeconds)
        let end = min(lastEnd?.addingTimeInterval(longYearSeconds) ?? horizon, horizon)
        return SeriesSpan(
            start: firstStart.addingTimeInterval(-longYearSeconds),
            end: CalendarDay.gregorian(in: zone).startOfDay(for: end)
        )
    }

    public func contains(_ occurrence: Date) -> Bool {
        occurrence < end
    }

    public func listWindows() -> [DateInterval] {
        let searchEnd = end.addingTimeInterval(Self.longYearSeconds)
        var windows: [DateInterval] = []
        var from = start
        while from < searchEnd {
            let to = min(from.addingTimeInterval(Self.windowYears * Self.longYearSeconds), searchEnd)
            windows.append(DateInterval(start: from, end: to))
            from = to
        }
        return windows
    }
}
