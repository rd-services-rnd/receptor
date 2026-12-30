import Foundation

struct HealthDaily: Sendable {
    static let maxDays = 366
    static let defaultDaysBeforeToday = 6

    let source: any HealthReading
    let time: HealthTimes

    func buildReply(_ args: ParsedArgs) async throws -> HealthReply {
        let (type, measure) = try HealthType.parseDaily(try args.getPositional(at: 0, label: "type (\(HealthType.dailyKeys))"))
        let (first, last) = try parseDays(args)
        let days = try await HealthDays(source: source, zone: time.zone, sleepDay: .midnightToMidnight).list(measure, first: first, last: last)
        let limited = try await HealthNotes(source: source, time: time).findLimited(type, startMs: first.toRange(in: time.zone).startMs)
        let notes = HealthNotes.listAverageNotes(days, today: time.today) + [limited].compactMap { $0 }
        return HealthReply(
            rows: days.contains(where: \.hasData) ? days.map { HealthDailyRow.build($0, type: type) } : [],
            empty: HealthNotes.buildEmpty(type, when: "between \(first.text) and \(last.text)"),
            note: notes.isEmpty ? nil : notes.joined(separator: " ")
        )
    }

    private func parseDays(_ args: ParsedArgs) throws -> (first: CalendarDay, last: CalendarDay) {
        let last = try args.findOpt("until").map { try time.parseDay($0, option: "until") } ?? time.today
        let first = try args.findOpt("since").map { try time.parseDay($0, option: "since") }
            ?? time.today.adding(days: -Self.defaultDaysBeforeToday)
        let span = first.countDays(to: last)
        guard span >= 0 else {
            throw UsageError("--until is before --since")
        }
        guard span <= Self.maxDays else {
            throw UsageError("at most a year at a time")
        }
        return (first, last)
    }
}
