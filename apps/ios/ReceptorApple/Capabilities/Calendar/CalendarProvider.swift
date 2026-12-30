import Foundation
import ReceptorCore
import ReceptorProtocol

struct CalendarProvider: CapabilityProvider {
    static let defaultSpanMs: Int64 = 7 * 86_400_000

    let source: any CalendarSource
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.calendarList, .calendarEvents]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment, access: (.calendar, source)) { printer in
            switch call.command {
            case .calendarEvents:
                try listEvents(call, printer: printer)
            default:
                try printer.emitList(source.listCalendars().map(Self.buildCalendar), environment: environment)
            }
        }
    }

    private func listEvents(_ call: IosCommandCall, printer: CommandPrinter) throws -> CommandOutcome {
        let time = environment.buildTime()
        let fromMs = try call.args.findOpt("from").map { try time.parse($0, option: "from", direction: .future) } ?? time.nowMs
        let toMs = try call.args.findOpt("to").map { try time.parse($0, option: "to", direction: .future) }
            ?? fromMs + Self.defaultSpanMs
        guard toMs > fromMs else {
            throw UsageError("--to must come after --from")
        }
        let calendarId = call.args.findOpt("calendar")
        if let calendarId, !source.listCalendars().contains(where: { $0.id == calendarId }) {
            throw Reasons.fail(.notFound, "No calendar with id \(calendarId).", hint: "Find ids with receptor calendar list.")
        }
        let events = source.listEvents(fromMs: fromMs, toMs: toMs, calendarId: calendarId)
            .sorted { $0.timing.startMs < $1.timing.startMs }
        let note = events.count > printer.limit ? ListLimit.buildMoreNote(shown: printer.limit) : nil
        return try printer.emitList(events.map { Self.buildEvent($0, time: time) }, note: note, environment: environment)
    }

    static func buildCalendar(_ calendar: CalendarInfo) -> CommandRecord {
        CommandRecord([
            "id": .string(calendar.id),
            "title": .string(calendar.title),
            "source": .text(calendar.source),
            "writable": .bool(calendar.isWritable),
        ])
    }

    static func buildEvent(_ event: CalendarEvent, time: CommandTime) -> CommandRecord {
        CommandRecord([
            "id": .string(event.id),
            "calendar": .string(event.calendar.title),
            "title": .string(event.title),
            "start": .string(time.format(event.timing.startMs)),
            "end": .string(time.format(event.timing.endMs)),
            "all_day": .bool(event.timing.isAllDay),
            "tz": .text(event.timing.timeZoneId),
            "repeats": event.isRepeating ? .bool(true) : nil,
            "occurrence": event.occurrenceMs.map { .string(time.format($0)) },
            "guests": event.guestCount > 0 ? .count(event.guestCount) : nil,
            "location": .text(event.location),
            "url": .text(event.url),
            "notes": .text(event.notes),
        ])
    }
}
