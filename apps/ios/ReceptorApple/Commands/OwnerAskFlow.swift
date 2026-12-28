import Foundation
import ReceptorCore
import ReceptorProtocol

struct OwnerQuestion: Sendable {
    let command: IosCommand
    let abilities: [IosAbility]
    let requestLine: String
    let auditLine: String
    var subject: AskSubject?
    var change: ChangePreview?
    var reason: String?
    var steps: [AskedAct] = []
}

protocol OwnerAsking: Sendable {
    func ask(_ question: OwnerQuestion, caller: CommandCaller) async -> CommandFailure?
}

struct OwnerAskFlow: OwnerAsking {
    let model: OwnerModel
    let clock: any Clock
    let ids: Ids

    func ask(_ question: OwnerQuestion, caller: CommandCaller) async -> CommandFailure? {
        let owner = AppCommandRunner.ownerName
        guard caller.deadline.hasTimeToAnswer(nowMs: clock.nowMs()) else {
            return CallDeadline.buildTooLateToAsk(ownerName: owner)
        }
        let request = CommandAsk(
            id: ids.short(),
            question: question,
            caller: caller
        )
        switch await model.ask(request) {
        case .approved:
            return nil
        case .declined where question.command == .batch:
            return BatchText.buildDeclined(ownerName: owner)
        case .noAnswer where question.command == .batch:
            return BatchText.buildNoAnswer(ownerName: owner)
        case .declined:
            return Reasons.fail(.declined, "\(owner) didn't allow this on the phone.")
        case .noAnswer:
            return Reasons.fail(.noAnswer, "\(owner) didn't answer on the phone in time. Nothing was done.")
        case .busy:
            return Reasons.fail(.busy, "A request is showing on the phone.", hint: "Try again in a moment.")
        }
    }
}
