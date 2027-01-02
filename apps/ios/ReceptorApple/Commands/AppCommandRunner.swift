import Foundation
import ReceptorCore
import ReceptorProtocol

final class AppCommandRunner: ReceptorCommandRunner, @unchecked Sendable {
    static let ownerName = "the owner"
    static let auditDetailLimit = 500

    private let clock: any Clock
    private let model: OwnerModel
    private let deviceNoun: String
    private let flow: CommandFlow
    private let readMarks: ReadMarks

    init(
        ownerStore: FileOwnerStore,
        audit: AuditLog,
        references: ActivityReferences,
        clock: any Clock,
        providers: [any CapabilityProvider],
        changes: any ChangeProviding,
        model: OwnerModel,
        asker: any OwnerAsking,
        readMarks: ReadMarks,
        deviceNoun: String,
        onUse: @escaping AgentUseHandler = { _ in }
    ) {
        self.clock = clock
        self.model = model
        self.deviceNoun = deviceNoun
        self.readMarks = readMarks
        var byCommand: [IosCommand: any CapabilityProvider] = [:]
        for provider in providers {
            for command in provider.commands {
                byCommand[command] = provider
            }
        }
        flow = CommandFlow(
            ownerStore: ownerStore,
            audit: audit,
            references: references,
            clock: clock,
            providers: byCommand,
            changes: changes,
            asker: asker,
            deviceNoun: deviceNoun,
            onUse: onUse
        )
    }

    func run(argv: [String], stdin: String?, input: ExecInput, context: ToolContext) async throws -> ToolResult {
        let startMs = clock.nowMs()
        let caller = CommandCaller(
            connectionId: context.principal.connectionId,
            agentName: context.principal.clientName,
            deadline: CallDeadline(arrivedAtMs: startMs),
            grant: context.principal.grant
        )
        if let overview = IosCommandHelp.findOverview(argv: argv, deviceNoun: deviceNoun) {
            return finish(.ok(overview), startMs: startMs)
        }
        let call: IosCommandCall
        do {
            call = try IosCommandCall.parse(argv: argv, stdin: stdin)
        } catch let error as IosCommandUsageError {
            return finish(CommandOutcome(output: error.message, exitCode: error.exitCode), startMs: startMs)
        }
        if call.isHelpWanted {
            return finish(.ok(IosCommandHelp.build(call.command)), startMs: startMs)
        }
        let outcome = call.command == .batch
            ? await runBatch(call, line: input.cmd, caller: caller)
            : await runOne(call, line: input.cmd, caller: caller)
        await model.refresh()
        return finish(outcome, startMs: startMs)
    }

    private func runOne(_ call: IosCommandCall, line: String, caller: CommandCaller) async -> CommandOutcome {
        let result = await flow.decideAndRun(call, line: line, caller: caller)
        flow.record(call, line: line, caller: caller, result: result)
        return result.outcome
    }

    private func runBatch(_ call: IosCommandCall, line: String, caller: CommandCaller) async -> CommandOutcome {
        let outcome: CommandOutcome = if case .refuse(let refusal) = flow.decide(call, caller: caller) {
            .refused(flow.buildFailure(refusal, caller: caller))
        } else {
            await BatchCommands.run(call, line: line, caller: caller, flow: flow, readMarks: readMarks)
        }
        if outcome.problem != nil {
            flow.record(call, line: line, caller: caller, result: CommandResult(outcome))
        }
        return outcome
    }

    private func finish(_ outcome: CommandOutcome, startMs: Int64) -> ToolResult {
        IosCommandOutput.buildResult(
            output: outcome.output,
            exitCode: outcome.exitCode,
            durationMs: clock.nowMs() - startMs
        )
    }
}
