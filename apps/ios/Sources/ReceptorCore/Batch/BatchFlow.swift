public enum PreparedStep<Ready: Sendable>: Sendable {
    case ready(Ready, items: Set<ChangedItem>)
    case refused(CommandOutcome)
}

public struct AskedStep<Ready: Sendable>: Sendable {
    public let step: BatchStep
    public let ready: Ready
}

public protocol BatchWork: Sendable {
    associatedtype Ready: Sendable

    func decide(_ step: BatchStep) -> IosGateDecision
    func buildFailure(_ refusal: IosGateRefusal) -> CommandFailure
    func prepare(_ step: BatchStep) async -> PreparedStep<Ready>
    func ask(_ asked: [AskedStep<Ready>]) async -> CommandFailure?
    func runApproved(_ asked: AskedStep<Ready>) async -> CommandResult
    func runUnasked(_ step: BatchStep) async -> CommandResult
    func askAndRun(_ step: BatchStep) async -> CommandResult
    func recordStep(_ step: BatchStep, _ result: CommandResult)
}

public struct BatchFlow<Work: BatchWork>: Sendable {
    private enum Preparation: Sendable {
        case ready([AskedStep<Work.Ready>])
        case refused(CommandOutcome)
    }

    private let work: Work
    private let deadline: CallDeadline
    private let clock: any Clock

    public init(work: Work, deadline: CallDeadline, clock: any Clock) {
        self.work = work
        self.deadline = deadline
        self.clock = clock
    }

    public func run(_ steps: [BatchStep], keepsGoing: Bool) async -> CommandOutcome {
        if let failure = findRefusal(steps) {
            return .refused(failure)
        }
        let asking = steps.filter(shouldAskWithBatch)
        if let failure = BatchRules.findTooMany(asking: asking.count) {
            return .refused(failure)
        }
        let preparation = await deadline.findInTime(clock: clock) { await prepareAll(asking) }
        switch preparation {
        case nil:
            return .refused(CallDeadline.buildOver())
        case .refused(let outcome):
            return outcome
        case .ready(let asked):
            if !asked.isEmpty, let failure = await work.ask(asked) {
                return .refused(failure)
            }
            if let failure = findRefusal(steps) {
                return .refused(failure)
            }
            return await runInOrder(steps, asked: asked, keepsGoing: keepsGoing)
        }
    }

    private func findRefusal(_ steps: [BatchStep]) -> CommandFailure? {
        for step in steps where !step.call.isHelpWanted {
            if case .refuse(let refusal) = work.decide(step) {
                return step.buildFailure(work.buildFailure(refusal))
            }
        }
        return nil
    }

    private func shouldAskWithBatch(_ step: BatchStep) -> Bool {
        guard !step.call.isHelpWanted, step.call.command != .camPhoto, case .ask = work.decide(step) else {
            return false
        }
        return true
    }

    private func prepareAll(_ asking: [BatchStep]) async -> Preparation {
        var asked: [AskedStep<Work.Ready>] = []
        var changes: [(step: Int, items: Set<ChangedItem>)] = []
        for step in asking {
            switch await work.prepare(step) {
            case .refused(let outcome):
                return .refused(step.buildOutcome(outcome))
            case .ready(let ready, let items):
                asked.append(AskedStep(step: step, ready: ready))
                changes.append((step.number, items))
            }
        }
        return BatchRules.findSameItem(changes).map { .refused(.refused($0)) } ?? .ready(asked)
    }

    private func runInOrder(_ steps: [BatchStep], asked: [AskedStep<Work.Ready>], keepsGoing: Bool) async -> CommandOutcome {
        let approved = Dictionary(uniqueKeysWithValues: asked.map { ($0.step.number, $0) })
        var report = BatchReport(steps: steps, keepsGoing: keepsGoing)
        for step in steps where !report.hasStopped {
            guard !deadline.isOver(nowMs: clock.nowMs()) else {
                report.stopForTime(before: step)
                break
            }
            let outcome = await runStep(step, approved: approved[step.number])
            report.record(step, output: outcome.output, exitCode: outcome.exitCode)
        }
        return CommandOutcome(output: report.output, exitCode: report.exitCode)
    }

    private func runStep(_ step: BatchStep, approved: AskedStep<Work.Ready>?) async -> CommandOutcome {
        guard !step.call.isHelpWanted else {
            return .ok(IosCommandHelp.build(step.call.command))
        }
        let result = await runGated(step, approved: approved)
        work.recordStep(step, result)
        return result.outcome
    }

    private func runGated(_ step: BatchStep, approved: AskedStep<Work.Ready>?) async -> CommandResult {
        let decision = work.decide(step)
        if case .refuse(let refusal) = decision {
            return CommandResult(.refused(work.buildFailure(refusal)))
        }
        if let approved {
            return await work.runApproved(approved)
        }
        if case .ask = decision {
            return await work.askAndRun(step)
        }
        return await deadline.findInTime(clock: clock) { await work.runUnasked(step) }
            ?? CommandResult(.refused(BatchReport.buildOutOfTime()))
    }
}
