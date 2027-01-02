import Foundation
import ReceptorCore
import ReceptorProtocol

struct ReadyCommand: Sendable {
    let subject: AskSubject?
    let change: ChangePreview?
    let run: @Sendable () async -> CommandOutcome
}

typealias AgentUseHandler = @Sendable (AgentUse) -> Void

struct CommandFlow: Sendable {
    let ownerStore: FileOwnerStore
    let audit: AuditLog
    let references: ActivityReferences
    let clock: any Clock
    let providers: [IosCommand: any CapabilityProvider]
    let changes: any ChangeProviding
    let asker: any OwnerAsking
    let deviceNoun: String
    var onUse: AgentUseHandler = { _ in }

    func decideAndRun(_ call: IosCommandCall, line: String, caller: CommandCaller) async -> CommandResult {
        let decision = decide(call, caller: caller)
        if case .refuse(let refusal) = decision {
            return CommandResult(.refused(buildFailure(refusal, caller: caller)))
        }
        if call.command.changeKind != nil {
            return await askAndChange(call, line: line, caller: caller)
        }
        if let camera = providers[call.command] as? CameraProvider {
            guard await camera.stage.isCurrent(caller.connectionId, caller.grant) else {
                return CommandResult(.refused(CameraStop.cancelled.buildFailure()))
            }
            guard let ticket = await camera.stage.reserve(caller.connectionId, grant: caller.grant) else {
                return CommandResult(.refused(CameraStop.inUse.buildFailure()))
            }
            var reserved = caller
            reserved.cameraTicket = ticket
            let outcome = await askAndRun(call, line: line, caller: reserved)
            await camera.stage.finish(ticket)
            return CommandResult(outcome)
        }
        if case .ask = decision {
            return CommandResult(await askAndRun(call, line: line, caller: caller))
        }
        return CommandResult(await runProvider(call, caller: caller))
    }

    func prepare(_ call: IosCommandCall, caller: CommandCaller) async -> PreparedStep<ReadyCommand> {
        if call.command.changeKind != nil {
            return await prepareChange(call, caller: caller)
        }
        guard let provider = providers[call.command] as? any PreparingProvider else {
            return .ready(ReadyCommand(subject: nil, change: nil) { await runProvider(call, caller: caller) }, items: [])
        }
        return switch await provider.prepare(call, caller: caller) {
        case .refused(let outcome): .refused(outcome)
        case .ready(let subject, let run):
            .ready(ReadyCommand(subject: subject, change: nil) {
                handleUse(call, caller: caller)
                return await run()
            }, items: [])
        }
    }

    func decide(_ call: IosCommandCall, caller: CommandCaller) -> IosGateDecision {
        ownerStore.find().decide(call: call, connectionId: caller.connectionId)
    }

    func buildFailure(_ refusal: IosGateRefusal, caller: CommandCaller) -> CommandFailure {
        refusal.buildFailure(ownerName: AppCommandRunner.ownerName, clientName: caller.agentName)
    }

    func runProvider(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        guard let provider = providers[call.command] else {
            return .refused(Reasons.fail(.unavailable, "Receptor can't run \(call.command.name) on this \(deviceNoun) yet."))
        }
        handleUse(call, caller: caller)
        return await provider.run(call, caller: caller)
    }

    private func handleUse(_ call: IosCommandCall, caller: CommandCaller) {
        if let use = AgentUse.command(call, connectionId: caller.connectionId) {
            onUse(use)
        }
    }

    func record(_ call: IosCommandCall, line: String, caller: CommandCaller, result: CommandResult) {
        let exitCode = result.outcome.exitCode
        guard call.command.tier != .metadata || exitCode != .ok else {
            return
        }
        let detail = result.item ?? CallAudit.buildDetail(call, line: line)
        let entry = audit.record(
            actor: caller.connectionId,
            action: call.command.auditAction.key,
            detail: String(detail.prefix(AppCommandRunner.auditDetailLimit)),
            outcome: exitCode == .ok ? AuditLog.okOutcome : exitCode.protocolName.lowercased()
        )
        if let subject = result.outcome.subject {
            references.add(subject, to: entry)
        }
    }

    private func askAndChange(_ call: IosCommandCall, line: String, caller: CommandCaller) async -> CommandResult {
        var item: String?
        do {
            guard let change = try await caller.deadline.findInTime(clock: clock, work: { [changes] in
                try await changes.prepare(call, caller: caller)
            }) else {
                return CommandResult(.refused(CallDeadline.buildOver()))
            }
            item = change.preview.item
            let outcome = try await ChangeFlow.run(change) { preview in
                await asker.ask(buildQuestion(call, line: line, change: preview), caller: caller)
            } findRefusal: {
                let refusal = findRefusal(call, caller: caller)
                if refusal == nil { handleUse(call, caller: caller) }
                return refusal
            }
            return CommandResult(outcome, item: item)
        } catch {
            return CommandResult(CapabilityRun.toOutcome(error, command: call.command), item: item)
        }
    }

    private func askAndRun(_ call: IosCommandCall, line: String, caller: CommandCaller) async -> CommandOutcome {
        switch await caller.deadline.findInTime(clock: clock, work: { await prepare(call, caller: caller) }) {
        case nil:
            return .refused(CallDeadline.buildOver())
        case .refused(let outcome):
            return outcome
        case .ready(let ready, _):
            let question = buildQuestion(call, line: line, subject: ready.subject)
            if caller.cameraTicket?.needsApproval != false, let failure = await asker.ask(question, caller: caller.reserving(call.msNeededAfterApproval)) {
                return .refused(failure)
            }
            if let failure = findRefusal(call, caller: caller) {
                return .refused(failure)
            }
            return await ready.run()
        }
    }

    private func prepareChange(_ call: IosCommandCall, caller: CommandCaller) async -> PreparedStep<ReadyCommand> {
        do {
            let change = try await changes.prepare(call, caller: caller)
            return .ready(ReadyCommand(subject: nil, change: change.preview) {
                handleUse(call, caller: caller)
                do {
                    return try await change.commit()
                } catch {
                    return CapabilityRun.toOutcome(error, command: call.command)
                }
            }, items: change.items)
        } catch {
            return .refused(CapabilityRun.toOutcome(error, command: call.command))
        }
    }

    private func findRefusal(_ call: IosCommandCall, caller: CommandCaller) -> CommandFailure? {
        guard case .refuse(let refusal) = decide(call, caller: caller) else {
            return nil
        }
        return buildFailure(refusal, caller: caller)
    }

    private func buildQuestion(
        _ call: IosCommandCall,
        line: String,
        subject: AskSubject? = nil,
        change: ChangePreview? = nil
    ) -> OwnerQuestion {
        OwnerQuestion(
            command: call.command,
            abilities: [call.ability].compactMap { $0 },
            requestLine: line,
            auditLine: CallAudit.buildLine(call, line: line),
            subject: subject,
            change: change,
            reason: call.reason
        )
    }
}
