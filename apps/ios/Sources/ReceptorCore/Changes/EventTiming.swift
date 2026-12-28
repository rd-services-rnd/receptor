import Foundation

public struct EventTiming: Sendable, Equatable {
    public let startMs: Int64
    public let endMs: Int64
    public let isAllDay: Bool
    public let timeZoneId: String?

    public init(startMs: Int64, endMs: Int64, isAllDay: Bool, timeZoneId: String?) {
        self.startMs = startMs
        self.endMs = endMs
        self.isAllDay = isAllDay
        self.timeZoneId = timeZoneId
    }

    static let startOption = "start"
    static let endOption = "end"
    static let allDayOption = "all-day"
    static let zoneOption = "tz"
    static let msPerMinute: Int64 = 60_000
    private static let msPerDay = 24 * 60 * msPerMinute

    static func parseNew(_ args: ParsedArgs, phoneZone: TimeZone) throws -> EventTiming {
        guard let start = args.findOpt(startOption) else {
            throw UsageError("missing --\(startOption)")
        }
        if args.hasFlag(allDayOption) {
            return try parseAllDay(args, start: start, phoneZone: phoneZone)
        }
        guard let end = args.findOpt(endOption) else {
            throw UsageError("missing --\(endOption)")
        }
        return try parseTimed(args, start: start, end: end, currentZoneId: phoneZone.identifier, phoneZone: phoneZone)
    }

    static func parseEdit(_ args: ParsedArgs, current: EventTiming, phoneZone: TimeZone) throws -> Edited<EventTiming> {
        guard let start = args.findOpt(startOption), let end = args.findOpt(endOption) else {
            let isPartial = args.findOpt(startOption) != nil || args.findOpt(endOption) != nil
                || args.findOpt(zoneOption) != nil || args.hasFlag(allDayOption)
            guard !isPartial else {
                throw UsageError("give --\(startOption) and --\(endOption) together to change the time")
            }
            return .kept
        }
        if args.hasFlag(allDayOption) {
            return .set(try parseAllDay(args, start: start, phoneZone: phoneZone))
        }
        let zoneId = current.isAllDay ? phoneZone.identifier : current.timeZoneId
        return .set(try parseTimed(args, start: start, end: end, currentZoneId: zoneId, phoneZone: phoneZone))
    }

    static func parseSeriesEdit(_ args: ParsedArgs, first: EventTiming, phoneZone: TimeZone) throws -> Edited<EventTiming> {
        guard args.findOpt(zoneOption) == nil, !args.hasFlag(allDayOption) else {
            throw UsageError("--\(zoneOption) and --\(allDayOption) can't be used with --\(EventTarget.seriesOption)")
        }
        guard args.findOpt(startOption) != nil || args.findOpt(endOption) != nil else {
            return .kept
        }
        guard let start = args.findOpt(startOption), let end = args.findOpt(endOption) else {
            throw UsageError("give --\(startOption) and --\(endOption) together to change the time")
        }
        guard !first.isAllDay else {
            throw UsageError("this series is all day, so it has no time to change")
        }
        let zone = first.timeZoneId.flatMap(TimeZone.init(identifier:)) ?? phoneZone
        let startClock = try ClockTime.parse(start, option: startOption)
        let endClock = try ClockTime.parse(end, option: endOption)
        let startDay = CalendarDay.build(first.startMs, zone: zone)
        let endDay = first.findSeriesEndDay(from: startClock, to: endClock, zone: zone)
        let buildAdvice = { (_: String) in "Use --\(EventTarget.occurrenceOption) to change one event instead" }
        return .set(try buildOrdered(
            startMs: WrittenTime.requireOneMoment(startDay, startClock, zone: zone, option: startOption, buildAdvice: buildAdvice),
            endMs: WrittenTime.requireOneMoment(endDay, endClock, zone: zone, option: endOption, buildAdvice: buildAdvice),
            timeZoneId: first.timeZoneId
        ))
    }

    private static func parseTimed(
        _ args: ParsedArgs,
        start: String,
        end: String,
        currentZoneId: String?,
        phoneZone: TimeZone
    ) throws -> EventTiming {
        let zoneId = try args.findOpt(zoneOption).map(parseZoneId) ?? currentZoneId
        let zone = zoneId.flatMap(TimeZone.init(identifier:)) ?? phoneZone
        guard case .moment(let startMs) = try WrittenTime.parse(start, option: startOption, zone: zone),
              case .moment(let endMs) = try WrittenTime.parse(end, option: endOption, zone: zone) else {
            throw UsageError("add a time to --\(startOption) and --\(endOption), or use --\(allDayOption)")
        }
        return try buildOrdered(startMs: startMs, endMs: endMs, timeZoneId: zoneId)
    }

    private static func parseAllDay(_ args: ParsedArgs, start: String, phoneZone: TimeZone) throws -> EventTiming {
        guard args.findOpt(zoneOption) == nil else {
            throw UsageError("--\(zoneOption) can't be used with --\(allDayOption)")
        }
        guard case .day(let first) = try WrittenTime.parse(start, option: startOption, zone: phoneZone),
              case .day(let last) = try WrittenTime.parse(args.findOpt(endOption) ?? start, option: endOption, zone: phoneZone) else {
            throw UsageError("--\(allDayOption) needs dates without a time")
        }
        let startMs = toMs(first.toStart(in: phoneZone))
        let endMs = toMs(last.toLastSecond(in: phoneZone))
        guard endMs > startMs else {
            throw UsageError("--\(endOption) can't come before --\(startOption)")
        }
        return EventTiming(startMs: startMs, endMs: endMs, isAllDay: true, timeZoneId: nil)
    }

    private func findSeriesEndDay(from start: ClockTime, to end: ClockTime, zone: TimeZone) -> CalendarDay {
        let lengthMs = endMs - startMs
        guard lengthMs <= Self.msPerDay else {
            return CalendarDay.build(endMs, zone: zone)
        }
        let startDay = CalendarDay.build(startMs, zone: zone)
        let isWholeDayKept = end == start && lengthMs == Self.msPerDay
        return end < start || isWholeDayKept ? startDay.toNextDay() : startDay
    }

    private static func buildOrdered(startMs: Int64, endMs: Int64, timeZoneId: String?) throws -> EventTiming {
        guard startMs.isMultiple(of: msPerMinute), endMs.isMultiple(of: msPerMinute) else {
            throw UsageError("--\(startOption) and --\(endOption) are set to the minute, so leave out the seconds")
        }
        guard endMs > startMs else {
            throw UsageError("--\(endOption) must come after --\(startOption)")
        }
        return EventTiming(startMs: startMs, endMs: endMs, isAllDay: false, timeZoneId: timeZoneId)
    }

    private static func parseZoneId(_ text: String) throws -> String {
        guard TimeZone.knownTimeZoneIdentifiers.contains(text) || text == TimeZone.gmt.identifier else {
            throw UsageError("--\(zoneOption) needs a time zone like Australia/Melbourne, got '\(text)'")
        }
        return text
    }

    private static func toMs(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 * 1000).rounded())
    }
}
