import Foundation
import ReceptorCore
import ReceptorProtocol

struct AuditProvider: CapabilityProvider {
    let audit: AuditLog
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.auditList, .auditVerify]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            switch call.command {
            case .auditVerify:
                return verify(printer: printer)
            default:
                return try list(call, caller: caller, printer: printer)
            }
        }
    }

    private func list(_ call: IosCommandCall, caller: CommandCaller, printer: CommandPrinter) throws -> CommandOutcome {
        let time = environment.buildTime()
        let since = call.args.findOpt("since")
        var entries = audit.recent(limit: since == nil ? printer.limit : ListLimit.find(call.command).most, actor: caller.connectionId)
        if let since {
            if let seq = Int64(since) {
                entries = entries.filter { $0.seq > seq }
            } else {
                let sinceMs = try time.parse(since, option: "since", direction: .past)
                entries = entries.filter { $0.ts >= sinceMs }
            }
        }
        let records = entries.map { entry in
            CommandRecord([
                "seq": .int(entry.seq),
                "time": .string(time.format(entry.ts)),
                "actor": .string(entry.actor),
                "action": .string(entry.action),
                "outcome": .string(entry.outcome),
                "detail": .string(entry.detail),
            ])
        }
        return try printer.emitList(records, environment: environment)
    }

    private func verify(printer: CommandPrinter) -> CommandOutcome {
        let verification = audit.verify()
        let text = printer.render(CommandRecord([
            "ok": .bool(verification.isOk),
            "entries": .int(verification.entries),
            "first_bad_seq": verification.firstBadSeq.map(JsonValue.int),
        ]))
        return CommandOutcome(output: text, exitCode: verification.isOk ? .ok : .failed)
    }
}
