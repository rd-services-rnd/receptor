import ReceptorCore

struct BatchCommands: BatchWork {
    let flow: CommandFlow
    let readMarks: ReadMarks
    let call: IosCommandCall
    let steps: [BatchStep]
    let line: String
    let caller: CommandCaller

    static func run(
        _ call: IosCommandCall,
        line: String,
        caller: CommandCaller,
        flow: CommandFlow,
        readMarks: ReadMarks
    ) async -> CommandOutcome {
        do {
            let steps = try BatchStep.parseAll(call.stdin)
            let work = BatchCommands(flow: flow, readMarks: readMarks, call: call, steps: steps, line: line, caller: caller)
            return await BatchFlow(work: work, deadline: caller.deadline, clock: flow.clock)
                .run(steps, keepsGoing: call.args.hasFlag(BatchText.keepGoingOption))
        } catch {
            return CapabilityRun.toOutcome(error, command: call.command)
        }
    }

    func decide(_ step: BatchStep) -> IosGateDecision {
        flow.decide(step.call, caller: caller)
    }

    func buildFailure(_ refusal: IosGateRefusal) -> CommandFailure {
        flow.buildFailure(refusal, caller: caller)
    }

    func prepare(_ step: BatchStep) async -> PreparedStep<ReadyCommand> {
        await flow.prepare(step.call, caller: caller)
    }

    func ask(_ asked: [AskedStep<ReadyCommand>]) async -> CommandFailure? {
        await flow.asker.ask(
            OwnerQuestion(
                command: call.command,
                abilities: listAbilities(),
                requestLine: line,
                auditLine: BatchText.buildAuditLine(asked.map { CallAudit.buildLine($0.step.call, line: $0.step.receptorLine) }),
                reason: call.reason,
                steps: asked.map {
                    AskedAct(
                        number: $0.step.number,
                        command: $0.step.call.command,
                        line: $0.step.receptorLine,
                        subject: $0.ready.subject,
                        change: $0.ready.change
                    )
                }
            ),
            caller: caller.reserving(call.msNeededAfterApproval)
        )
    }

    func runApproved(_ asked: AskedStep<ReadyCommand>) async -> CommandResult {
        CommandResult(await asked.ready.run(), item: asked.ready.change?.item)
    }

    func runUnasked(_ step: BatchStep) async -> CommandResult {
        CommandResult(await flow.runProvider(step.call, caller: caller))
    }

    func askAndRun(_ step: BatchStep) async -> CommandResult {
        await flow.decideAndRun(step.call, line: step.receptorLine, caller: caller)
    }

    func recordStep(_ step: BatchStep, _ result: CommandResult) {
        flow.record(step.call, line: step.receptorLine, caller: caller, result: result)
        if result.outcome.exitCode == .ok {
            readMarks.markStep(step.call.command, connectionId: caller.connectionId)
        }
    }

    private func listAbilities() -> [IosAbility] {
        let used = Set(steps.compactMap(\.call.ability))
        return IosAbility.allCases.filter(used.contains)
    }
}
