import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct CameraCommandTests {
    private static let everyAbility = Set(IosAbility.allCases)

    private static func parse(_ line: String) throws -> IosCommandCall {
        try IosCommandCall.parse(argv: line.split(separator: " ").map(String.init))
    }

    @Test(arguments: [("cam photo", CameraLens.back), ("cam photo --lens back", .back), ("cam photo --lens front", .front)])
    func theLensIsBackUnlessTheAgentNamesFront(line: String, lens: CameraLens) throws {
        #expect(try CameraLens.parse(Self.parse(line)) == lens)
    }

    @Test(arguments: [
        ("cam photo --lens side", "Use --lens back or --lens front."),
        ("cam photo --lens back --lens front", "Use cam photo [--lens back|front] [--out PATH]."),
    ])
    func aLensThatDoesNotExistIsAUsageError(line: String, message: String) throws {
        #expect(throws: UsageError(message)) { try CameraLens.parse(Self.parse(line)) }
    }

    @Test(arguments: AgentMode.allCases)
    func everyModeThatCanActAsksAndReadOnlyIsRefused(mode: AgentMode) throws {
        let decision = IosCommandGate.decide(
            call: try Self.parse("cam photo"),
            agent: .build(mode),
            isPausedEverywhere: false,
            isAgentPaused: false,
            deviceAbilities: Self.everyAbility,
            agentAbilities: Self.everyAbility,
            canAskToChange: false
        )
        if mode == .readOnly {
            #expect(decision == .refuse(.readOnly))
        } else if case .ask = decision {
            #expect(mode.settings.canAct)
        } else {
            Issue.record("\(mode) took a photo without asking")
        }
    }

    @Test func activityHoldsTheLensAndNoPath() throws {
        let line = "receptor cam photo --lens front --out out/secret.jpg --why receipt"
        let call = try Self.parse(String(line.dropFirst("receptor ".count)))

        #expect(CallAudit.buildLine(call, line: line) == "receptor cam photo")
        #expect(CallAudit.buildDetail(call, line: line) == "front")
        #expect(CallAudit.buildDetail(try Self.parse("cam photo --lens side"), line: line) == "")
    }

    @Test func otherCommandsKeepTheirAuditText() throws {
        let line = "receptor contacts search Kate"
        #expect(CallAudit.buildDetail(try Self.parse("contacts search Kate"), line: line) == line)
        #expect(CallAudit.buildDetail(try Self.parse("photos save out/a.jpg"), line: line) == "")
    }

    @Test func theAnswerComesEarlyEnoughToTakeThePhoto() throws {
        let deadline = CallDeadline(arrivedAtMs: 0)
        let call = try Self.parse("cam photo")

        let answer = deadline.reserving(call.msNeededAfterApproval)

        #expect(answer.endsAtMs == deadline.endsAtMs - 8_000)
        #expect(call.msNeededAfterApproval > Int64(CameraShot.countdownSeconds) * 1_000)
        #expect(deadline.reserving(try Self.parse("contacts search x").msNeededAfterApproval) == deadline)
    }

    @Test func theOwnersWordsNameTheAgentAndTheLens() {
        #expect(CameraText.buildAttempt(.back) == "take a photo with the back camera")
        #expect(CameraText.buildInUse(agentName: "Claude", lens: .front) == "Claude is using the front camera")
        #expect(CameraText.buildCountdown(secondsLeft: 3) == "Taking a photo in 3…")
    }
}
