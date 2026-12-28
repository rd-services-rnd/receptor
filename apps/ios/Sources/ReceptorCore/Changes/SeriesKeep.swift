import Foundation

public struct SeriesKeep: Sendable, Equatable {
    public struct Restore: Sendable, Equatable {
        public let index: Int
        public let event: CalendarEvent
    }

    public let returnedIndexes: [Int]
    public let restores: [Restore]
    public let hasLostDate: Bool

    public var isKept: Bool {
        returnedIndexes.isEmpty && restores.isEmpty && !hasLostDate
    }

    public static func build(before: [CalendarEvent], after: [CalendarEvent], zone: TimeZone) -> SeriesKeep {
        let oldDates = Dictionary(before.map { (findDay($0, zone: zone), $0) }) { first, _ in first }
        let newDays = Set(after.map { findDay($0, zone: zone) })
        var returnedIndexes: [Int] = []
        var restores: [Restore] = []
        for (index, event) in after.enumerated() {
            guard let old = oldDates[findDay(event, zone: zone)] else {
                returnedIndexes.append(index)
                continue
            }
            if old.isDetached, !event.isDetached || !hasSameContent(event, old) {
                restores.append(Restore(index: index, event: old))
            }
        }
        return SeriesKeep(
            returnedIndexes: returnedIndexes,
            restores: restores,
            hasLostDate: !newDays.isSuperset(of: oldDates.keys)
        )
    }

    public func requireKept() throws {
        let hint = "Change single dates with --\(EventTarget.occurrenceOption) TIME instead."
        guard !hasLostDate else {
            throw Reasons.fail(.failed, "That change would remove a date from the series. Nothing was done.", hint: hint)
        }
        guard isKept else {
            throw Reasons.fail(.failed, "Dates changed or deleted on their own can't be kept. Nothing was done.", hint: hint)
        }
    }

    private static func findDay(_ event: CalendarEvent, zone: TimeZone) -> CalendarDay {
        let ms = event.occurrenceMs ?? event.timing.startMs
        return CalendarDay.build(Date(timeIntervalSince1970: Double(ms) / 1000), zone: zone)
    }

    private static func hasSameContent(_ first: CalendarEvent, _ second: CalendarEvent) -> Bool {
        first.title == second.title
            && first.timing == second.timing
            && (first.location ?? "") == (second.location ?? "")
            && (first.notes ?? "") == (second.notes ?? "")
            && first.url == second.url
    }
}
