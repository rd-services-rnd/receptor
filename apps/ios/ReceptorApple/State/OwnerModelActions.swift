import Foundation
import ReceptorCore
import ReceptorProtocol

extension OwnerModel {
    @discardableResult
    func setAgentAbility(_ ability: IosAbility, isOn: Bool, agent: AgentSummary) async -> OwnerProof {
        let change = state.planAgentAbility(ability, isOn: isOn, connectionId: agent.id, name: agent.savedName)
        return await apply(change, reason: OwnerReasons.share([ability], with: agent.name))
    }

    @discardableResult
    func setAgentChanges(_ isOn: Bool, agent: AgentSummary) async -> OwnerProof {
        let change = state.planAgentChanges(isOn: isOn, connectionId: agent.id, name: agent.savedName)
        return await apply(change, reason: OwnerReasons.changes(for: agent.name))
    }

    @discardableResult
    func setMode(_ mode: AgentMode, agent: AgentSummary) async -> OwnerProof {
        let change = state.planMode(mode, connectionId: agent.id, name: agent.savedName)
        return await apply(change, reason: OwnerReasons.mode(mode, for: agent.name))
    }

    @discardableResult
    func pauseEverything() async -> OwnerProof {
        let proof = await apply(state.planPauseEverything(atMs: clock.nowMs()), reason: OwnerReasons.pause)
        declineWaitingAsk { _ in true }
        return proof
    }

    @discardableResult
    func resumeEverything() async -> OwnerProof {
        await apply(state.planResumeEverything(), reason: OwnerReasons.resume)
    }

    @discardableResult
    func pauseAgent(_ agent: AgentSummary) async -> OwnerProof {
        let change = state.planAgentPause(true, connectionId: agent.id, name: agent.savedName, atMs: clock.nowMs())
        let proof = await apply(change, reason: OwnerReasons.pause)
        declineWaitingAsk { $0.agentId == agent.id }
        return proof
    }

    @discardableResult
    func resumeAgent(_ agent: AgentSummary) async -> OwnerProof {
        let change = state.planAgentPause(false, connectionId: agent.id, name: agent.savedName, atMs: clock.nowMs())
        return await apply(change, reason: OwnerReasons.resume(agent.name))
    }

    func disconnect(_ agent: AgentSummary) async {
        declineWaitingAsk { $0.agentId == agent.id }
        await apply(state.planDisconnect(connectionId: agent.id, name: agent.savedName), reason: OwnerReasons.pause)
        authority?.revoke(connectionId: agent.id)
        refresh()
    }

    nonisolated func handleRemoval(_ removed: RemovedConnection) {
        guard Thread.isMainThread else {
            Task { @MainActor in cleanUp(removed) }
            return
        }
        MainActor.assumeIsolated { cleanUp(removed) }
    }

    private func cleanUp(_ removed: RemovedConnection) {
        let change = ownerStore.find().planRemoved(connectionIds: [removed.id])
        if change.isChange, !ownerStore.save(change.after) {
            AppLog.record(.ownerChangeNotSaved)
        }
        declineWaitingAsk { $0.agentId == removed.id }
        if let ref = removed.hostedRef { onConnectionEnded?(ref) }
        forgetSession?(removed.id)
        onConnectionRemoved?(removed)
        refresh()
    }

    nonisolated func handleReplacement(_ replaced: ReplacedSignIn) {
        Task { @MainActor in endReplacedSignIn(replaced) }
    }

    private func endReplacedSignIn(_ replaced: ReplacedSignIn) {
        declineWaitingAsk { $0.agentId == replaced.connectionId }
        if let ref = replaced.endedRef { onConnectionEnded?(ref) }
        forgetSession?(replaced.connectionId)
        onSignedOut?(replaced.connectionId)
        refresh()
    }

    func applyRemote(_ narrowing: RemoteNarrowing) -> NarrowingResult {
        if case .signOut(let ref) = narrowing {
            guard let authority else { return .refused }
            let agent = authority.findHostedConnection(ref)
            let signedOut = authority.signOut(ref)
            if let agent { onSignedOut?(agent.id) }
            endSignInWaitIfUnfinished()
            guard let connection = signedOut else {
                refresh()
                return .applied
            }
            forgetSession?(connection.id)
            declineWaitingAsk { $0.agentId == connection.id }
            audit.record(actor: OwnerAuditAction.ownerActor, action: OwnerAuditAction.signInEnded.key,
                         detail: connection.name, outcome: AuditLog.okOutcome)
            refresh()
            return .applied
        }
        let local = narrowing.resolvingHostedRef(in: oauthStore.listConnections())
        let names = Dictionary(agents.map { ($0.id, $0.savedName) }, uniquingKeysWith: { first, _ in first })
        let change = ownerStore.find().planRemoteNarrowing(local, agentNames: names, atMs: clock.nowMs())
        guard !change.isChange || ownerStore.save(change.after) else {
            AppLog.record(.ownerChangeNotSaved)
            refresh()
            return .refused
        }
        for note in change.notes {
            audit.record(actor: OwnerAuditAction.ownerActor, action: note.action.key, detail: note.detail, outcome: note.outcome)
        }
        for connectionId in change.listRemovedConnectionIds() {
            authority?.revoke(connectionId: connectionId)
        }
        declineWaitingAsk { change.after.pause.isPaused || change.after.findAgent($0.agentId)?.pause.isPaused != false }
        refresh()
        return .applied
    }

    private func declineWaitingAsk(where isMatch: (CommandAsk) -> Bool) {
        guard let request = pendingAsk, isMatch(request) else {
            return
        }
        declinePendingAsk(id: request.id)
    }
}
