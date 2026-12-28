import Foundation

enum PastDay: Equatable {
    case today
    case yesterday
    case weekday(String)
    case date(String)

    static let weekDays = 6

    static func find(
        _ moment: Date,
        now: Date,
        calendar: Calendar = .current,
        locale: Locale = .current
    ) -> PastDay {
        let day = calendar.startOfDay(for: moment)
        let daysAgo = calendar.dateComponents([.day], from: day, to: calendar.startOfDay(for: now)).day
        let style = Date.FormatStyle(locale: locale, calendar: calendar, timeZone: calendar.timeZone)
        return switch daysAgo {
        case 0: .today
        case 1: .yesterday
        case let days? where days <= weekDays: .weekday(day.formatted(style.weekday(.wide)))
        default: .date(day.formatted(style.day().month(.wide)))
        }
    }

    static func buildClockOrDay(
        _ ms: Int64,
        nowMs: Int64,
        calendar: Calendar = .current,
        locale: Locale = .current
    ) -> String {
        let day = find(TimeText.toDate(ms), now: TimeText.toDate(nowMs), calendar: calendar, locale: locale)
        return day == .today ? TimeText.buildClock(ms) : day.title
    }

    static func buildClockWithDay(
        _ ms: Int64,
        nowMs: Int64,
        calendar: Calendar = .current,
        locale: Locale = .current
    ) -> String {
        let clock = TimeText.buildClock(ms)
        let day = find(TimeText.toDate(ms), now: TimeText.toDate(nowMs), calendar: calendar, locale: locale)
        return day.phrase.map { "\($0) at \(clock)" } ?? clock
    }

    var title: String {
        switch self {
        case .today: "Today"
        case .yesterday: "Yesterday"
        case .weekday(let name), .date(let name): name
        }
    }

    private var phrase: String? {
        switch self {
        case .today: nil
        case .yesterday: "yesterday"
        case .weekday(let name), .date(let name): "on \(name)"
        }
    }
}
