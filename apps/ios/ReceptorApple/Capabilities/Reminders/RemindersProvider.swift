import Foundation
import ReceptorCore
import ReceptorProtocol

struct RemindersProvider: CapabilityProvider {
    let source: any RemindersSource
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.remindersLists, .remindersList]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment, access: (.reminders, source)) { printer in
            switch call.command {
            case .remindersList:
                try await listReminders(call, printer: printer)
            default:
                try printer.emitList(source.listLists().map(CalendarProvider.buildCalendar), environment: environment)
            }
        }
    }

    private func listReminders(_ call: IosCommandCall, printer: CommandPrinter) async throws -> CommandOutcome {
        let time = environment.buildTime()
        let listId = call.args.findOpt("list")
        if let listId, !source.listLists().contains(where: { $0.id == listId }) {
            throw Reasons.fail(.notFound, "No reminder list with id \(listId).", hint: "Find ids with receptor reminders lists.")
        }
        let sinceMs = try call.args.findOpt("since").map { try time.parse($0, option: "since", direction: .past) }
        let items = await source.listReminders(listId: listId, includeDone: call.args.hasFlag("done"))
            .map { (item: $0, dueMs: $0.due.toMs(in: environment.timeZone) ?? Int64.max) }
            .filter { entry in sinceMs.map { entry.dueMs >= $0 } ?? true }
            .sorted { ($0.dueMs, $0.item.title) < ($1.dueMs, $1.item.title) }
            .map(\.item)
        return try printer.emitList(items.map { Self.buildReminder($0, time: time) }, environment: environment)
    }

    static func buildReminder(_ item: ReminderItem, time: CommandTime) -> CommandRecord {
        CommandRecord([
            "id": .string(item.id),
            "list": .string(item.list.title),
            "title": .string(item.title),
            "due": item.due.buildText(formatMoment: time.format).map { .string($0) },
            "done": .bool(item.isDone),
            "completed": item.completedMs.map { .string(time.format($0)) },
            "repeats": item.repeats == nil ? nil : .bool(true),
            "priority": item.priority > 0 ? .count(item.priority) : nil,
            "notes": .text(item.notes),
        ])
    }
}
