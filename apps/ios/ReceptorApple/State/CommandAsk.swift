import Foundation
import ReceptorCore
import ReceptorProtocol

struct CommandAsk: Identifiable, Sendable, Equatable {
    let id: String
    let agentId: String
    let agentName: String
    let command: IosCommand
    let abilities: [IosAbility]
    let commandLine: String
    let reason: String?
    let auditDetail: String
    let subject: AskSubject?
    let change: ChangePreview?
    let steps: [AskedAct]
    let cameraTicket: CameraSession.Ticket?
    let expiresAtMs: Int64

    init(id: String, question: OwnerQuestion, caller: CommandCaller) {
        self.id = id
        agentId = caller.connectionId
        agentName = RequestText.toVisibleLine(caller.agentName)
        command = question.command
        abilities = question.abilities
        commandLine = RequestText.toVisible(question.requestLine)
        reason = question.reason.flatMap(RequestText.toReason)
        auditDetail = "\(caller.agentName)\(ActivityLine.answerSeparator)\(question.auditLine)"
        subject = question.subject?.toVisible()
        change = question.change
        steps = question.steps.map { $0.toVisible() }
        cameraTicket = caller.cameraTicket
        expiresAtMs = caller.deadline.endsAtMs
    }

    var title: String {
        "\(agentName) wants to \(attempt)"
    }

    var attempt: String {
        guard steps.isEmpty else {
            return BatchText.buildAttempt(steps.map(\.asked))
        }
        guard case .photo = subject else {
            return CommandText.buildAttempt(command, change: change)
        }
        return CameraText.attempt
    }

    var approveVerb: String {
        steps.count > 1 ? "Approve all \(BatchText.countThings(steps.map(\.asked)))" : "Approve"
    }

    var leavesDevice: Bool {
        command.leavesDevice || steps.contains(where: \.command.leavesDevice)
    }

    var undoneBand: String? {
        ([change] + steps.map(\.change)).compactMap { $0?.band }.first
    }

    var onlyItem: String? {
        steps.count > 1 ? nil : (change ?? steps.first?.change)?.item
    }

    func findHeading(_ step: AskedAct) -> String? {
        steps.count > 1 ? "\(step.number). \(step.title)" : nil
    }

    var auditLimit: Int {
        AppCommandRunner.auditDetailLimit * max(1, steps.count)
    }
}

enum CommandAskAnswer: Sendable, Equatable, CaseIterable {
    case approved
    case declined
    case noAnswer
    case busy

    static func find(auditOutcome: String) -> CommandAskAnswer? {
        allCases.first { $0.auditOutcome == auditOutcome }
    }

    var auditOutcome: String {
        switch self {
        case .approved: AuditLog.okOutcome
        case .declined: RefusalReason.declined.key
        case .noAnswer: ExitCode.timeout.protocolName.lowercased()
        case .busy: RefusalReason.busy.key
        }
    }
}

enum OwnerProof: Sendable, Equatable {
    case proven
    case notProven(BiometricOutcome)
    case refusedByIos
}
