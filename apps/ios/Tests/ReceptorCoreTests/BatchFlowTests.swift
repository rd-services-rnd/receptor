import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct BatchFlowTests {
    private let work = FakeBatchWork()

    private func run(_ lines: String..., keepsGoing: Bool = false) async throws -> CommandOutcome {
        let steps = try BatchStep.parseAll(lines.joined(separator: "\n"))
        return await BatchFlow(work: work, deadline: CallDeadline(arrivedAtMs: 0), clock: work.clock).run(steps, keepsGoing: keepsGoing)
    }

    @Test func theOwnerIsAskedOnceForTheStepsThatAskAndAllRunInOrder() async throws {
        let outcome = try await run("status", "calendar delete A", "contacts search Sam", "calendar delete B")

        #expect(work.log == [
            "prepare 2", "prepare 4", "ask 2, 4", "run 1", "record 1 OK", "approved 2", "record 2 OK", "run 3", "record 3 OK", "approved 4", "record 4 OK",
        ])
        #expect(outcome == .ok("1 ok       said 1\n2 ok       said 2\n3 ok       said 3\n4 ok       said 4\n"))
    }

    @Test func aBatchThatNeverAsksRunsWithoutARequest() async throws {
        #expect(try await run("status", "contacts search Sam").exitCode == .ok)
        #expect(work.log == ["run 1", "record 1 OK", "run 2", "record 2 OK"])
    }

    @Test func oneRefusedStepRefusesTheWholeBatchBeforeAnythingIsAskedOrRun() async throws {
        work.refusals[3] = .abilityRefusal
        let outcome = try await run("calendar delete A", "status", "contacts search Sam")

        #expect(work.log.isEmpty)
        #expect(outcome.output.hasPrefix("receptor: ability-off: step 3 (contacts search): "))
        #expect(outcome.exitCode == .denied)
    }

    @Test func aStepThatCantBePreparedIsNamedAndNothingIsAsked() async throws {
        work.unprepared[2] = .refused(Reasons.fail(.notFound, "No event with id B.", hint: "Find ids."))
        let outcome = try await run("calendar delete A", "calendar delete B", "calendar delete C")

        #expect(outcome == .refused(Reasons.fail(.notFound, "step 2 (calendar delete): No event with id B.", hint: "Find ids.")))
        #expect(work.log == ["prepare 1", "prepare 2"])
    }

    @Test func twoStepsThatChangeOneItemAreRefusedBeforeAsking() async throws {
        let outcome = try await run("calendar delete A", "status", "calendar edit A --title B")

        #expect(outcome.output == "receptor: failed: Steps 1 and 3 change the same event. Nothing in the batch ran.\nhint: Send them separately.\n")
        #expect(work.log == ["prepare 1", "prepare 3"])
    }

    @Test func moreThanTwentyStepsThatAskAreRefusedBeforeAnyIsPrepared() async throws {
        let steps = (1...21).map { "calendar delete E\($0)" }.joined(separator: "\n")

        #expect(try await run(steps).output.contains("this one has 21."))
        #expect(work.log.isEmpty)
    }

    @Test(arguments: [RefusalReason.declined, .noAnswer, .busy])
    func withoutApprovalNothingRuns(reason: RefusalReason) async throws {
        work.answer = Reasons.fail(reason, "No.")

        #expect(try await run("status", "calendar delete A") == .refused(Reasons.fail(reason, "No.")))
        #expect(work.log == ["prepare 2", "ask 2"])
    }

    @Test func aPauseWhileTheOwnerIsAskedStopsEveryStep() async throws {
        work.onAsk = { [work] in work.refusals[2] = .pausedEverywhere }
        let outcome = try await run("status", "calendar delete A")

        #expect(outcome.output.hasPrefix("receptor: paused: step 2 (calendar delete): "))
        #expect(work.log == ["prepare 2", "ask 2"])
    }

    @Test func aPauseBetweenStepsStopsTheRest() async throws {
        work.onRun = { [work] number in work.refusals[2] = number == 1 ? .pausedEverywhere : nil }
        let outcome = try await run("calendar delete A", "calendar delete B", "calendar delete C")

        #expect(work.log.suffix(3) == ["approved 1", "record 1 OK", "record 2 UNAVAILABLE"])
        #expect(outcome.output.hasSuffix("2 failed   calendar delete B (exit 69)\n           Done: 1. Not run: 3 to 3.\n"))
    }

    @Test func aFailureStopsUnlessToldToKeepGoing() async throws {
        work.outcomes[2] = .refused(Reasons.fail(.failed, "It changed."))
        let stopped = try await run("status", "calendar delete A", "status")
        #expect(stopped.output == """
        receptor: failed: It changed.
        1 ok       said 1
        2 failed   calendar delete A (exit 1)
                   Done: 1. Not run: 3 to 3.

        """)
        let finished = try await run("status", "calendar delete A", "status", keepsGoing: true)
        #expect(finished.output.hasSuffix("2 failed   calendar delete A (exit 1)\n3 ok       said 3\n"))
        #expect(finished.exitCode == .failed)
    }

    @Test func aPhotoAsksByItselfWhenItsTurnComes() async throws {
        #expect(try await run("calendar delete A", "cam photo", "status").exitCode == .ok)
        #expect(work.log == [
            "prepare 1", "ask 1", "approved 1", "record 1 OK", "ask and run 2", "record 2 OK", "run 3", "record 3 OK",
        ])
    }

    @Test func aStepThatOnlyBeganToAskAfterTheRequestAsksByItself() async throws {
        work.onRun = { [work] _ in work.asksEveryStep = true }
        _ = try await run("status", "contacts search Sam")
        #expect(work.log == ["run 1", "record 1 OK", "ask and run 2", "record 2 OK"])
    }

    @Test func helpIsPrintedWithoutAskingOrRunning() async throws {
        let outcome = try await run("calendar delete --help")
        #expect(outcome.output.hasPrefix("1 ok       calendar delete --help\n           receptor calendar delete <id> [options]\n"))
        #expect(work.log.isEmpty)
    }

    @Test func noStepStartsOnceTheTimeIsUp() async throws {
        work.onRun = { [work] _ in work.clock.now = CallDeadline.callMs }
        let outcome = try await run("calendar delete A", "calendar delete B", "status")

        #expect(outcome.exitCode == .timeout)
        #expect(outcome.output == """
        receptor: The call ran out of time before step 2.
        1 ok       said 1
                   Done: 1. Not run: 2 to 3.

        """)
        #expect(work.log.last == "record 1 OK")
    }

    @Test func aReadThatOutlivesTheCallIsCutShortAndDoesNotClaimItDidNothing() async throws {
        work.onRun = { [work] number in work.clock.now = number == 2 ? CallDeadline.callMs : 0 }
        let outcome = try await run("status", "loc fix", "status")

        #expect(work.log.last == "record 2 TIMEOUT")
        #expect(outcome.output.hasPrefix("receptor: The call ran out of time during this step.\nhint: "))
        #expect(outcome.output.hasSuffix("2 failed   loc fix (exit 124)\n           Done: 1. Not run: 3 to 3.\n"))
    }

    @Test func aCallThatRunsOutWhilePreparingAsksNothing() async throws {
        work.onPrepare = { [work] in work.clock.now = CallDeadline.callMs }
        #expect(try await run("calendar delete A") == .refused(CallDeadline.buildOver()))
        #expect(work.log == ["prepare 1"])
    }
}

private extension IosGateRefusal {
    static let abilityRefusal = IosGateRefusal.agentAbilityOff(.contacts)
}

private final class SetClock: Clock, @unchecked Sendable {
    var now: Int64 = 0

    func nowMs() -> Int64 {
        now
    }
}

private final class FakeBatchWork: BatchWork, @unchecked Sendable {
    let clock = SetClock()
    var log: [String] = []
    var refusals: [Int: IosGateRefusal] = [:]
    var unprepared: [Int: CommandOutcome] = [:]
    var outcomes: [Int: CommandOutcome] = [:]
    var answer: CommandFailure?
    var asksEveryStep = false
    var onPrepare: () -> Void = {}
    var onAsk: () -> Void = {}
    var onRun: (Int) -> Void = { _ in }

    func decide(_ step: BatchStep) -> IosGateDecision {
        if let refusal = refusals[step.number] {
            return .refuse(refusal)
        }
        return step.call.command.tier == .outbound || asksEveryStep ? .ask(.outbound) : .run
    }

    func buildFailure(_ refusal: IosGateRefusal) -> CommandFailure {
        refusal.buildFailure(ownerName: "the owner", clientName: "Claude")
    }

    func prepare(_ step: BatchStep) async -> PreparedStep<Int> {
        log.append("prepare \(step.number)")
        onPrepare()
        if let outcome = unprepared[step.number] {
            return .refused(outcome)
        }
        return .ready(step.number, items: [ChangedItem(noun: "event", id: step.call.positionals.first ?? "")])
    }

    func ask(_ asked: [AskedStep<Int>]) async -> CommandFailure? {
        log.append("ask " + asked.map { String($0.ready) }.joined(separator: ", "))
        onAsk()
        return answer
    }

    func runApproved(_ asked: AskedStep<Int>) async -> CommandResult {
        run(asked.step, as: "approved")
    }

    func runUnasked(_ step: BatchStep) async -> CommandResult {
        run(step, as: "run")
    }

    func askAndRun(_ step: BatchStep) async -> CommandResult {
        run(step, as: "ask and run")
    }

    func recordStep(_ step: BatchStep, _ result: CommandResult) {
        log.append("record \(step.number) \(result.outcome.exitCode.protocolName)")
    }

    private func run(_ step: BatchStep, as word: String) -> CommandResult {
        log.append("\(word) \(step.number)")
        onRun(step.number)
        return CommandResult(outcomes[step.number] ?? .ok("said \(step.number)\n"))
    }
}
