import Foundation

extension OwnerState {
    public func planRemoteNarrowing(
        _ narrowing: RemoteNarrowing,
        agentNames: [String: String],
        atMs: Int64
    ) -> OwnerChange {
        switch narrowing {
        case .signOut:
            return .none(self)
        case .pause:
            return planRemotePause(atMs: atMs)
        case .pauseAgent(let ref):
            return planRemoteAgentPause(ref, name: agentNames[ref.value] ?? ref.value, atMs: atMs)
        case .revokeConnection(let ref):
            return planRemoteRevoke(ref, name: agentNames[ref.value] ?? ref.value)
        case .disconnectAll:
            return planRemoteDisconnectAll()
        }
    }

    private func planRemotePause(atMs: Int64) -> OwnerChange {
        guard !pause.isPaused else {
            return .none(self)
        }
        let note = OwnerAuditNote(action: .remotePause, detail: RemoteNarrowing.pausePlace)
        return OwnerChange(before: self, after: with(pause: .paused(atMs: atMs)), needsBiometric: false, notes: [note])
    }

    private func planRemoteAgentPause(_ ref: ConnectionRef, name: String, atMs: Int64) -> OwnerChange {
        guard let agent = findAgent(ref.value) else {
            return planMissingConnection(ref, action: .remotePauseAgent)
        }
        guard !agent.pause.isPaused else {
            return .none(self)
        }
        var updated = agents
        updated[ref.value] = agent.with(pause: .paused(atMs: atMs))
        let note = OwnerAuditNote(action: .remotePauseAgent, detail: name)
        return OwnerChange(before: self, after: with(agents: updated), needsBiometric: false, notes: [note])
    }

    private func planRemoteRevoke(_ ref: ConnectionRef, name: String) -> OwnerChange {
        guard findAgent(ref.value) != nil else {
            return planMissingConnection(ref, action: .remoteRevoke)
        }
        var remaining = agents
        remaining[ref.value] = nil
        let note = OwnerAuditNote(action: .remoteRevoke, detail: "\(name) (\(ref.value))")
        return OwnerChange(before: self, after: with(agents: remaining), needsBiometric: false, notes: [note])
    }

    private func planRemoteDisconnectAll() -> OwnerChange {
        let note = OwnerAuditNote(action: .remoteDisconnectAll, detail: "")
        return OwnerChange(before: self, after: with(agents: [:]), needsBiometric: false, notes: [note])
    }

    private func planMissingConnection(_ ref: ConnectionRef, action: OwnerAuditAction) -> OwnerChange {
        let note = OwnerAuditNote(action: action, detail: ref.value, outcome: RemoteNarrowing.noSuchConnectionOutcome)
        return OwnerChange(before: self, after: self, needsBiometric: false, notes: [note])
    }
}
