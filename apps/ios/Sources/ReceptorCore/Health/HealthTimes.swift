import Foundation

public struct HealthTimes: Sendable {
    static let nowWord = "now"
    static let msPerMinute: Int64 = 60_000
    static let msPerDay: Int64 = 86_400_000

    public let nowMs: Int64
    public let zone: TimeZone

    public init(nowMs: Int64, zone: TimeZone) {
        self.nowMs = nowMs
        self.zone = zone
    }

    var today: CalendarDay {
        CalendarDay.build(Self.toDate(nowMs), zone: zone)
    }

    func parse(_ text: String, option: String) throws -> Int64 {
        let trimmed = text.trimmingCharacters(in: .whitespaces)
        if trimmed == Self.nowWord {
            return nowMs
        }
        if let agoMs = Self.findLengthMs(trimmed) {
            return nowMs - agoMs
        }
        switch try WrittenTime.parse(trimmed, option: option, zone: zone) {
        case .day(let day): return Self.toMs(day.toStart(in: zone))
        case .moment(let ms): return ms
        }
    }

    func parseDay(_ text: String, option: String) throws -> CalendarDay {
        CalendarDay.build(Self.toDate(try parse(text, option: option)), zone: zone)
    }

    func parseUntil(_ text: String, option: String) throws -> Int64 {
        let trimmed = text.trimmingCharacters(in: .whitespaces)
        guard Self.findLengthMs(trimmed) == nil, trimmed != Self.nowWord,
              case .day(let day) = try WrittenTime.parse(trimmed, option: option, zone: zone) else {
            return try parse(trimmed, option: option)
        }
        return Self.toMs(day.adding(days: 1).toStart(in: zone))
    }

    func parseMinute(_ text: String, option: String) throws -> Int64 {
        let trimmed = text.trimmingCharacters(in: .whitespaces)
        if trimmed == Self.nowWord || Self.findLengthMs(trimmed) != nil {
            return Self.toWholeMinute(try parse(trimmed, option: option))
        }
        guard case .moment(let ms) = try WrittenTime.parse(trimmed, option: option, zone: zone) else {
            throw UsageError("\(option) needs a time as well as a date, e.g. 2026-10-14T09:30")
        }
        guard ms.isMultiple(of: Self.msPerMinute) else {
            throw UsageError("\(option) is set to the minute, so leave out the seconds")
        }
        return ms
    }

    func format(_ ms: Int64) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.string(from: Self.toDate(ms))
    }

    static func toWholeMinute(_ ms: Int64) -> Int64 {
        ms - ms % msPerMinute
    }

    static func toMs(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 * 1000).rounded())
    }

    static func toDate(_ ms: Int64) -> Date {
        Date(timeIntervalSince1970: Double(ms) / 1000)
    }

    private static func findLengthMs(_ text: String) -> Int64? {
        guard let match = text.wholeMatch(of: /([0-9]{1,6})([mhdw])/), let count = Int64(match.1) else {
            return nil
        }
        let unitMs: Int64 = switch match.2 {
        case "m": msPerMinute
        case "h": 60 * msPerMinute
        case "d": msPerDay
        default: 7 * msPerDay
        }
        return count * unitMs
    }
}

extension CalendarDay {
    var text: String {
        String(format: "%04d-%02d-%02d", year, month, day)
    }

    func adding(days: Int) -> CalendarDay {
        let calendar = Self.gregorian(in: .gmt)
        let date = calendar.date(byAdding: .day, value: days, to: toStart(in: .gmt)) ?? .distantPast
        return Self.build(date, zone: .gmt)
    }

    func countDays(to other: CalendarDay) -> Int {
        let seconds = other.toStart(in: .gmt).timeIntervalSince(toStart(in: .gmt))
        return Int((seconds / 86_400).rounded())
    }
}
