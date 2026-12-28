import Foundation

enum HealthSleepDay: Sendable, Equatable {
    case midnightToMidnight
    case eveningToEvening

    private static let eveningHour = 18

    func toRange(_ day: CalendarDay, in zone: TimeZone) -> HealthRange {
        switch self {
        case .midnightToMidnight: day.toRange(in: zone)
        case .eveningToEvening:
            HealthRange(
                startMs: day.adding(days: -1).toMs(hour: Self.eveningHour, in: zone),
                endMs: day.toMs(hour: Self.eveningHour, in: zone)
            )
        }
    }
}

private extension CalendarDay {
    func toMs(hour: Int, in zone: TimeZone) -> Int64 {
        let parts = DateComponents(year: year, month: month, day: day, hour: hour)
        return HealthTimes.toMs(Self.gregorian(in: zone).date(from: parts) ?? .distantPast)
    }
}
