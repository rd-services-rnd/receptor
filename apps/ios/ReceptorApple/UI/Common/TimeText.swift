import Foundation

enum TimeText {
    static let justNowMs: Int64 = 60_000
    static let millisecondsPerSecond: Double = 1000
    static let secondsPerMinute = 60
    static let countdownFormat = "%d:%02d"

    static func toDate(_ ms: Int64) -> Date {
        Date(timeIntervalSince1970: Double(ms) / millisecondsPerSecond)
    }

    static func nowMs() -> Int64 {
        Int64(Date().timeIntervalSince1970 * millisecondsPerSecond)
    }

    static func buildAgo(_ ms: Int64, nowMs: Int64) -> String {
        guard nowMs - ms >= justNowMs else {
            return "just now"
        }
        let formatter = RelativeDateTimeFormatter()
        formatter.unitsStyle = .short
        return formatter.localizedString(for: toDate(ms), relativeTo: toDate(nowMs))
    }

    static func buildClock(_ ms: Int64) -> String {
        toDate(ms).formatted(date: .omitted, time: .shortened)
    }

    static func buildDay(_ ms: Int64) -> String {
        toDate(ms).formatted(.dateTime.day().month(.wide))
    }

    static func buildFull(_ ms: Int64) -> String {
        toDate(ms).formatted(date: .long, time: .shortened)
    }

    static func buildCountdown(seconds: Int) -> String {
        let clamped = max(0, seconds)
        return String(format: countdownFormat, clamped / secondsPerMinute, clamped % secondsPerMinute)
    }
}
