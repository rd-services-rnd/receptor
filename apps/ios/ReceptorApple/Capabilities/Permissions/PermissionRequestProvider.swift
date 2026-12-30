import ReceptorCore

struct PermissionRequestProvider: CapabilityProvider {
    static let waitingState = "waiting"
    static let declinedState = "declined"

    let store: VersionedFileStore<PermissionRequestLog>
    let usable: UsableAbilities
    let ids: Ids
    let audit: AuditLog
    let onAsked: @Sendable (PermissionRequest, _ agentName: String) async -> Void
    let environment: CommandEnvironment

    var commands: Set<IosCommand> {
        [.permsRequest]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            let input = try PermissionRequestInput.parse(call.args)
            await usable.refresh()
            if let missing = input.abilities.first(where: { !usable.isOnThisPhone($0) }) {
                throw PermissionRequestText.buildNotOnThisPhone(missing)
            }
            let needed = input.abilities.filter { !usable.canUse(caller.connectionId, $0) }
            let open = needed.isEmpty ? nil : try await ask(
                PermissionRequest(
                    id: ids.short(),
                    connectionId: caller.connectionId,
                    abilities: needed,
                    words: input.words,
                    askedAtMs: environment.clock.nowMs()
                ),
                agentName: caller.agentName
            )
            let records = input.abilities.map { Self.buildRecord($0, isNeeded: needed.contains($0), open: open) }
            return try printer.emitList(records, environment: environment)
        }
    }

    private func ask(_ wanted: PermissionRequest, agentName: String) async throws -> PermissionRequest {
        switch try decide(wanted) {
        case .ask(let request):
            let keys = request.abilities.map(\.key).joined(separator: ", ")
            audit.record(
                actor: request.connectionId,
                action: OwnerAuditAction.permsRequest.key,
                detail: "\(keys): \(request.words.text)"
            )
            await onAsked(request, agentName)
            return request
        case .waiting(let earlier):
            return earlier
        case .declined(let turnedDown, let notAsked):
            throw PermissionRequestText.buildDeclined(ownerName: AppCommandRunner.ownerName, turnedDown: turnedDown, notAsked: notAsked)
        case .busy:
            throw OwnerRequestRefusals.buildBusy()
        }
    }

    private func decide(_ wanted: PermissionRequest) throws -> PermissionRequestDecision {
        let nowMs = environment.clock.nowMs()
        let decision = store.change { log in
            let current = log.removingMet(nowMs: nowMs, canUse: usable.canUse)
            let decision = current.decide(wanted, nowMs: nowMs)
            guard case .ask(let request) = decision else {
                return (current, decision)
            }
            return (current.adding(request, nowMs: nowMs), decision)
        }
        guard let decision else {
            throw Reasons.fail(.failed, "Receptor couldn't save the request.")
        }
        return decision
    }

    private static func buildRecord(_ ability: IosAbility, isNeeded: Bool, open: PermissionRequest?) -> CommandRecord {
        let waiting = isNeeded ? open.flatMap { $0.abilities.contains(ability) ? $0 : nil } : nil
        let state = isNeeded ? (waiting == nil ? declinedState : waitingState) : StatusProvider.onWord
        return CommandRecord([
            "ability": .string(ability.key),
            "state": .string(state),
            "expires": waiting.map { .string(FileLink.formatTime($0.expiresAtMs)) },
        ])
    }
}
