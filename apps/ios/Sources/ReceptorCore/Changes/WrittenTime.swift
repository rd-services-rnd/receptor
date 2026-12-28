import Foundation

struct CalendarDay: Sendable, Hashable {
    let year: Int
    let month: Int
    let day: Int

    static let years = 1900...2200

    static func find(year: Int, month: Int, day: Int) -> CalendarDay? {
        guard years.contains(year) else {
            return nil
        }
        let parts = DateComponents(year: year, month: month, day: day)
        guard let date = gregorian(in: .gmt).date(from: parts) else {
            return nil
        }
        let written = CalendarDay(year: year, month: month, day: day)
        return build(date, zone: .gmt) == written ? written : nil
    }

    static func build(_ date: Date, zone: TimeZone) -> CalendarDay {
        let parts = gregorian(in: zone).dateComponents([.year, .month, .day], from: date)
        return CalendarDay(year: parts.year ?? 0, month: parts.month ?? 0, day: parts.day ?? 0)
    }

    static func build(_ ms: Int64, zone: TimeZone) -> CalendarDay {
        build(Date(timeIntervalSince1970: Double(ms) / 1000), zone: zone)
    }

    func toNextDay() -> CalendarDay {
        CalendarDay.build(toStart(in: .gmt).addingTimeInterval(24 * 3600), zone: .gmt)
    }

    static func gregorian(in zone: TimeZone) -> Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        return calendar
    }

    func toStart(in zone: TimeZone) -> Date {
        let calendar = Self.gregorian(in: zone)
        return calendar.startOfDay(for: calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12)) ?? .distantPast)
    }

    func toLastSecond(in zone: TimeZone) -> Date {
        let calendar = Self.gregorian(in: zone)
        let noon = calendar.date(from: DateComponents(year: year, month: month, day: day + 1, hour: 12)) ?? .distantPast
        return calendar.startOfDay(for: noon).addingTimeInterval(-1)
    }
}

struct ClockTime: Sendable, Equatable, Comparable {
    let hour: Int
    let minute: Int
    let second: Int

    static func build(_ ms: Int64, zone: TimeZone) -> ClockTime {
        let date = Date(timeIntervalSince1970: Double(ms) / 1000)
        let parts = CalendarDay.gregorian(in: zone).dateComponents([.hour, .minute, .second], from: date)
        return ClockTime(hour: parts.hour ?? 0, minute: parts.minute ?? 0, second: parts.second ?? 0)
    }

    static func find(hour: Int, minute: Int, second: Int = 0) -> ClockTime? {
        guard (0...23).contains(hour), (0...59).contains(minute), (0...59).contains(second) else {
            return nil
        }
        return ClockTime(hour: hour, minute: minute, second: second)
    }

    static func < (earlier: ClockTime, later: ClockTime) -> Bool {
        (earlier.hour, earlier.minute, earlier.second) < (later.hour, later.minute, later.second)
    }

    static func parse(_ text: String, option: String) throws -> ClockTime {
        guard let match = text.trimmingCharacters(in: .whitespaces).wholeMatch(of: /([0-9]{2}):([0-9]{2})/),
              let hour = Int(match.1), let minute = Int(match.2), let clock = find(hour: hour, minute: minute) else {
            throw UsageError("--\(option) needs a time of day like 09:30 with --series, got '\(text)'")
        }
        return clock
    }
}

enum WrittenTime: Sendable, Equatable {
    case day(CalendarDay)
    case moment(Int64)

    private static let daySearchSeconds: TimeInterval = 26 * 3600

    static func parse(_ text: String, option: String, zone: TimeZone) throws -> WrittenTime {
        let pattern = /([0-9]{4})-([0-9]{2})-([0-9]{2})(?:[T ]([0-9]{2}):([0-9]{2})(?::([0-9]{2}))?(Z|[+-][0-9]{2}:[0-9]{2})?)?/
        let trimmed = text.trimmingCharacters(in: .whitespaces)
        guard let match = trimmed.wholeMatch(of: pattern),
              let year = Int(match.1), let month = Int(match.2), let dayOfMonth = Int(match.3),
              let day = CalendarDay.find(year: year, month: month, day: dayOfMonth) else {
            throw buildUnreadable(text, option: option)
        }
        guard let hourText = match.4, let minuteText = match.5 else {
            return .day(day)
        }
        guard let hour = Int(hourText), let minute = Int(minuteText), let second = Int(match.6 ?? "0"),
              let clock = ClockTime.find(hour: hour, minute: minute, second: second) else {
            throw buildUnreadable(text, option: option)
        }
        guard let offsetText = match.7 else {
            return .moment(try requireOneMoment(day, clock, zone: zone, option: option) { "Add an offset such as \($0)" })
        }
        guard let offsetSeconds = findOffsetSeconds(offsetText) else {
            throw buildUnreadable(text, option: option)
        }
        return .moment(toMs(toUtcSeconds(day, clock) - Double(offsetSeconds)))
    }

    static func requireOneMoment(
        _ day: CalendarDay,
        _ clock: ClockTime,
        zone: TimeZone,
        option: String,
        buildAdvice: (_ offset: String) -> String
    ) throws -> Int64 {
        let moments = listMoments(day, clock, zone: zone)
        guard let first = moments.first else {
            throw UsageError("--\(option) is a time that is skipped when the clocks change in \(zone.identifier)")
        }
        guard moments.count == 1 else {
            throw UsageError("--\(option) happens twice when the clocks change in \(zone.identifier). \(buildAdvice(buildOffset(first, zone: zone)))")
        }
        return first
    }

    static func listMoments(_ day: CalendarDay, _ clock: ClockTime, zone: TimeZone) -> [Int64] {
        let utcSeconds = toUtcSeconds(day, clock)
        let offsets = Set([-daySearchSeconds, 0, daySearchSeconds].map {
            zone.secondsFromGMT(for: Date(timeIntervalSince1970: utcSeconds + $0))
        })
        return offsets.map { (offset: $0, seconds: utcSeconds - Double($0)) }
            .filter { zone.secondsFromGMT(for: Date(timeIntervalSince1970: $0.seconds)) == $0.offset }
            .map { toMs($0.seconds) }
            .sorted()
    }

    static func buildOffset(_ ms: Int64, zone: TimeZone) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = zone
        formatter.dateFormat = "xxx"
        return formatter.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }

    private static func toUtcSeconds(_ day: CalendarDay, _ clock: ClockTime) -> TimeInterval {
        day.toStart(in: .gmt).timeIntervalSince1970 + Double(clock.hour * 3600 + clock.minute * 60 + clock.second)
    }

    private static func findOffsetSeconds(_ text: Substring) -> Int? {
        if text == "Z" {
            return 0
        }
        let parts = text.dropFirst().split(separator: ":").compactMap { Int($0) }
        guard parts.count == 2, parts[0] <= 14, parts[1] <= 59 else {
            return nil
        }
        return (text.hasPrefix("-") ? -1 : 1) * (parts[0] * 3600 + parts[1] * 60)
    }

    private static func toMs(_ seconds: TimeInterval) -> Int64 {
        Int64((seconds * 1000).rounded())
    }

    private static func buildUnreadable(_ text: String, option: String) -> UsageError {
        UsageError("--\(option) needs a date like 2026-10-14 or a time like 2026-10-14T09:30, got '\(text)'")
    }
}
