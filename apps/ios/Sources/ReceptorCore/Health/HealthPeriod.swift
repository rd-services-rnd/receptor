public enum HealthPeriod: Int, CaseIterable, Sendable, Equatable, Hashable {
    case week = 7
    case month = 30
    case quarter = 90

    public static let standard = HealthPeriod.week

    public var days: Int {
        rawValue
    }

    static func parse(_ text: String?) throws -> HealthPeriod {
        guard let text else {
            return .standard
        }
        guard let days = Int(text), let period = HealthPeriod(rawValue: days) else {
            throw UsageError("--days takes 7, 30 or 90, got '\(text)'")
        }
        return period
    }
}

struct HealthPeriodDays: Sendable, Equatable {
    let previousFirst: CalendarDay
    let first: CalendarDay
    let last: CalendarDay

    static func build(_ period: HealthPeriod, today: CalendarDay) -> HealthPeriodDays {
        let first = today.adding(days: -period.days)
        return HealthPeriodDays(
            previousFirst: first.adding(days: -period.days),
            first: first,
            last: today.adding(days: -1)
        )
    }
}
