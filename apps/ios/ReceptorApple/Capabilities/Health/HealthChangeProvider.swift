import Foundation
import ReceptorCore

struct HealthChangeProvider: Sendable {
    let source: any HealthReading
    let store: any HealthEntryStoring
    let owners: any HealthOwnerStoring

    func prepare(
        _ call: IosCommandCall,
        caller: CommandCaller,
        environment: CommandEnvironment,
        text: ItemTimeText
    ) async throws -> PreparedChange<CommandOutcome> {
        try await HealthAccessCheck.requireAsked(source, ownerName: AppCommandRunner.ownerName)
        let printer = try CommandPrinter.parse(call, files: environment.files.scoped(to: caller.connectionId))
        let changes = HealthChanges(
            store: store,
            owners: owners,
            time: environment.buildHealthTimes(),
            text: text,
            connectionId: caller.connectionId,
            ownerName: AppCommandRunner.ownerName
        )
        return try await changes.prepare(call).map { Self.emit($0, printer: printer) }
    }

    private static func emit(_ result: HealthChangeResult, printer: CommandPrinter) -> CommandOutcome {
        switch result {
        case .written(let type, let ids, let note) where ids.count == 1:
            printer.emit(CommandRecord([
                "written": .string(type.key),
                "id": .string(ids[0]),
                "note": note.map(JsonValue.string),
            ]))
        case .written(_, let ids, let note):
            .ok("\(ids.count) of \(ids.count) added\n" + (note.map { "note: \($0)\n" } ?? ""))
        case .deleted(let count): .ok("\(count) of \(count) deleted\n")
        }
    }
}
