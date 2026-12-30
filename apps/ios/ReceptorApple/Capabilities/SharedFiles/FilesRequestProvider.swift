import Foundation
import ReceptorCore
import ReceptorProtocol

struct FilesRequestProvider: CapabilityProvider {
    static let waitingState = "waiting"
    static let sharedState = "shared"

    let shared: SharedFiles
    let ids: Ids
    let audit: AuditLog
    let onAsked: @Sendable (FileRequest, _ agentName: String) async -> Void
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.filesRequest]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let request = FileRequest(
                id: ids.short(),
                connectionId: caller.connectionId,
                words: try RequestWords.parse(call.positionals[0]),
                askedAtMs: environment.clock.nowMs()
            )
            switch try decide(request) {
            case .ask:
                audit.record(actor: caller.connectionId, action: OwnerAuditAction.filesRequest.key, detail: request.words.text)
                await onAsked(request, caller.agentName)
                return printer.emit(Self.buildWaiting(request))
            case .waiting(let earlier):
                return printer.emit(Self.buildWaiting(earlier))
            case .shared(let item):
                return printer.emit(CommandRecord(["state": .string(Self.sharedState), "path": .string(item.agentPath)]))
            case .declined:
                throw FileReachText.buildDeclined(ownerName: AppCommandRunner.ownerName)
            case .busy:
                throw OwnerRequestRefusals.buildBusy()
            }
        }
    }

    private func decide(_ request: FileRequest) throws -> FileRequestDecision {
        let nowMs = environment.clock.nowMs()
        let decision = shared.store.change { state in
            let decision = state.decideRequest(request.words, connectionId: request.connectionId, nowMs: nowMs)
            return (decision == .ask ? state.adding(request, nowMs: nowMs) : state, decision)
        }
        guard let decision else {
            throw Reasons.fail(.failed, "Receptor couldn't save the request.")
        }
        return decision
    }

    private static func buildWaiting(_ request: FileRequest) -> CommandRecord {
        CommandRecord([
            "state": .string(waitingState),
            "expires": .string(FileLink.formatTime(request.expiresAtMs)),
        ])
    }
}
