import Foundation
import ReceptorCore

protocol ChangeProviding: Sendable {
    func prepare(_ call: IosCommandCall, caller: CommandCaller) async throws -> PreparedChange<CommandOutcome>
}

struct ItemChangeProvider: ChangeProviding {
    static let deletedKey = "deleted"

    let contacts: any ContactsSource
    let calendar: any CalendarSource
    let reminders: any RemindersSource
    let health: HealthChangeProvider
    let environment: CommandEnvironment
    let locale: Locale

    func prepare(_ call: IosCommandCall, caller: CommandCaller) async throws -> PreparedChange<CommandOutcome> {
        let printer = try CommandPrinter.parse(call, files: environment.files.scoped(to: caller.connectionId))
        let time = environment.buildTime()
        let text = ItemTimeText(zone: environment.timeZone, locale: locale)
        switch call.command.ability {
        case .contacts:
            try await requireChange(.contacts, source: contacts)
            return try ContactChanges(store: contacts).prepare(call).map {
                Self.emit($0, printer: printer, toItem: { .contact(id: $0.id) }, build: ContactsProvider.buildFull)
            }
        case .calendar:
            try await requireChange(.calendar, source: calendar)
            return try EventChanges(store: calendar, time: text).prepare(call).map {
                Self.emit($0, printer: printer, toItem: ActivityItem.build) { CalendarProvider.buildEvent($0, time: time) }
            }
        case .reminders:
            try await requireChange(.reminders, source: reminders)
            return try ReminderChanges(store: reminders, time: text).prepare(call).map {
                Self.emit($0, printer: printer, toItem: { .reminder(id: $0.id) }) { RemindersProvider.buildReminder($0, time: time) }
            }
        case .health:
            return try await health.prepare(call, caller: caller, environment: environment, text: text)
        default:
            throw Reasons.fail(.unavailable, "\(call.command.name) changes nothing on this phone.")
        }
    }

    private func requireChange(_ ability: IosAbility, source: any IosAccessSource) async throws {
        if let failure = await IosAccessCheck.requireChange(ability, source: source) {
            throw failure
        }
    }

    private static func emit<Item>(
        _ result: ChangeResult<Item>,
        printer: CommandPrinter,
        toItem: (Item) -> ActivityItem,
        build: (Item) -> CommandRecord
    ) -> CommandOutcome {
        switch result {
        case .saved(let item): printer.emit(build(item)).about(toItem(item))
        case .deleted(let id): printer.emit(CommandRecord(["id": .string(id), deletedKey: .bool(true)]))
        }
    }
}
