import Foundation

public struct StepDay: Sendable, Equatable {
    public let date: String
    public let startMs: Int64
    public let endMs: Int64

    public init(date: String, startMs: Int64, endMs: Int64) {
        self.date = date
        self.startMs = startMs
        self.endMs = endMs
    }
}

public enum StepDays {
    public static let mostDays = 7
    public static let enoughDays = 3
    public static let keptMs: Int64 = 7 * 86_400_000
    public static let emptyText = "(no complete days with steps)"
    public static let sourceNote = "Note: this is the iPhone's own count. Steps taken with only a watch aren't in it. "
        + "Today and days without a full count are left out. "
        + "iOS keeps only the last \(mostDays) days, so the oldest is usually one of them."
    static let tooFewDays = "fewer than \(enoughDays) complete days, so there isn't enough yet for an average."
    static let option = "days"

    public static func parse(_ args: ParsedArgs) throws -> Int? {
        guard let text = args.findOpt(option) else {
            return nil
        }
        guard let days = Int(text), (1...mostDays).contains(days) else {
            throw UsageError("--\(option) takes 1 to \(mostDays), got '\(text)'")
        }
        return days
    }

    public static func listComplete(_ count: Int, nowMs: Int64, zone: TimeZone) -> [StepDay] {
        let today = CalendarDay.build(nowMs, zone: zone)
        return (1...count).reversed().compactMap { ago in
            let day = today.adding(days: -ago)
            let range = day.toRange(in: zone)
            guard range.startMs >= nowMs - keptMs else {
                return nil
            }
            return StepDay(date: day.text, startMs: range.startMs, endMs: range.endMs)
        }
    }

    public static func listNotes(counted: Int) -> [String] {
        guard counted < enoughDays else {
            return [sourceNote]
        }
        return [sourceNote, "Note: \(tooFewDays)"]
    }
}
