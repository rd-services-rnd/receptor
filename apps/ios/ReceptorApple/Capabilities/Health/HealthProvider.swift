import Foundation
import ReceptorCore
import ReceptorProtocol

struct HealthProvider: CapabilityProvider {
    let source: any HealthReading
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.healthTypes, .healthRead, .healthDaily, .healthSummary]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let reads = HealthReads(
                source: source,
                time: environment.buildHealthTimes(),
                ownerName: AppCommandRunner.ownerName
            )
            let reply = try await reads.buildReply(call, limit: printer.limit)
            guard printer.outPath != nil, !reply.rows.isEmpty else {
                return .ok(Self.render(reply, printer: printer, maxBytes: ReplyFit.maxBytes))
            }
            let text = Self.render(reply, printer: printer)
            let fileExtension = printer.isJson ? CommandPrinter.jsonLinesExtension : CommandPrinter.tableExtension
            let name = OutputFileName.build(command: call.command, nowMs: environment.clock.nowMs(), fileExtension: fileExtension)
            let written = try printer.files.writeHealth(Data(text.utf8), named: name)
            let count = reply.rows.count == 1 ? "1 record" : "\(reply.rows.count) records"
            return .ok("\(count) written to \(written). Receptor deletes it the next time it runs after a day.\n")
        }
    }

    static func render(_ reply: HealthReply, printer: CommandPrinter, maxBytes: Int = Int.max) -> String {
        guard !reply.rows.isEmpty else {
            let note = [reply.empty, reply.note].compactMap { $0 }.joined(separator: " ")
            return printer.isJson
                ? CommandRecord(["records": .count(0), "note": .string(note)]).toJsonLine() + "\n"
                : "(\(note))\n"
        }
        let fit = ReplyFit.build(printer.renderList(reply.rows.map(toRecord)), keepingLines: printer.isJson ? 1 : 2, maxBytes: maxBytes)
        guard let note = reply.buildNote(isCut: fit.isCut) else {
            return fit.text
        }
        return fit.text + (printer.isJson ? CommandRecord(["note": .string(note)]).toJsonLine() : "note: \(note)") + "\n"
    }

    private static func toRecord(_ row: HealthRow) -> CommandRecord {
        CommandRecord(fields: row.fields.map { CommandField(key: $0.key, value: $0.value) })
    }
}

extension CommandEnvironment {
    func buildHealthTimes() -> HealthTimes {
        HealthTimes(nowMs: clock.nowMs(), zone: timeZone)
    }
}
