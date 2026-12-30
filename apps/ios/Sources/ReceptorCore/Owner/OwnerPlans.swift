import Foundation
import ReceptorProtocol

extension OwnerState {
    public func planShare(_ ability: IosAbility, with shares: [AgentShare]) -> OwnerChange {
        guard ability != .health else {
            return .none(self)
        }
        return planShare(ability, to: with(deviceAbilities: deviceAbilities.union([ability])), shares: shares)
    }

    public func planHealthConsent(atMs: Int64, shares: [AgentShare]) -> OwnerChange {
        guard !usableDeviceAbilities.contains(.health) else {
            return .none(self)
        }
        return planShare(.health, to: withHealth(consent: HealthConsent(atMs: atMs)), shares: shares)
    }

    private func planShare(_ ability: IosAbility, to turnedOn: OwnerState, shares: [AgentShare]) -> OwnerChange {
        let phoneNotes = usableDeviceAbilities.contains(ability)
            ? []
            : [buildTurnedOnNote(ability)]
        let start = OwnerChange(before: self, after: turnedOn, needsBiometric: true, notes: phoneNotes)
        return shares.reduce(start) { change, share in
            let next = change.after.planAgentAbility(
                ability,
                isOn: share.isOn,
                connectionId: share.connectionId,
                name: share.name
            )
            return OwnerChange(before: self, after: next.after, needsBiometric: true, notes: change.notes + next.notes)
        }
    }

    private func planHealthWithdrawal() -> OwnerChange {
        let after = withoutHealth()
        guard after != self else {
            return .none(self)
        }
        let note = OwnerAuditNote(action: .abilityOff, detail: "This phone: \(IosAbility.health.label)")
        return OwnerChange(before: self, after: after, needsBiometric: false, notes: [note])
    }

    public func planStopSharing(_ ability: IosAbility) -> OwnerChange {
        guard ability != .health else {
            return planHealthWithdrawal()
        }
        guard deviceAbilities.contains(ability) else {
            return .none(self)
        }
        let note = OwnerAuditNote(action: .abilityOff, detail: "This phone: \(ability.label)")
        let after = with(deviceAbilities: deviceAbilities.subtracting([ability]))
        return OwnerChange(before: self, after: after, needsBiometric: false, notes: [note])
    }

    public func planAgentAbility(_ ability: IosAbility, isOn: Bool, connectionId: String, name: String) -> OwnerChange {
        guard let agent = findAgent(connectionId), agent.abilities.contains(ability) != isOn else {
            return .none(self)
        }
        let abilities = isOn ? agent.abilities.union([ability]) : agent.abilities.subtracting([ability])
        let note = OwnerAuditNote(action: isOn ? .abilityOn : .abilityOff, detail: "\(name): \(ability.label)")
        return OwnerChange(
            before: self,
            after: withAgent(connectionId, agent.with(abilities: abilities)),
            needsBiometric: isOn,
            notes: [note]
        )
    }

    public func planAgentChanges(isOn: Bool, connectionId: String, name: String) -> OwnerChange {
        guard let agent = findAgent(connectionId), agent.canAskToChange != isOn else {
            return .none(self)
        }
        return OwnerChange(
            before: self,
            after: withAgent(connectionId, agent.with(canAskToChange: isOn)),
            needsBiometric: isOn,
            notes: [OwnerAuditNote(action: isOn ? .changesOn : .changesOff, detail: name)]
        )
    }

    public func planMode(_ mode: AgentMode, connectionId: String, name: String) -> OwnerChange {
        guard let agent = findAgent(connectionId) else {
            return .none(self)
        }
        let record = AgentRecord.build(mode)
        guard record != agent.record else {
            return .none(self)
        }
        let note = OwnerAuditNote(action: .modeSet, detail: "\(name): \(mode.label)")
        return OwnerChange(
            before: self,
            after: withAgent(connectionId, agent.with(record: record)),
            needsBiometric: record.settings.isWiderSomewhere(than: agent.record.settings),
            notes: [note]
        )
    }

    public func planPauseEverything(atMs: Int64) -> OwnerChange {
        guard !pause.isPaused else {
            return .none(self)
        }
        let note = OwnerAuditNote(action: .accessPause, detail: "Everything")
        return OwnerChange(before: self, after: with(pause: .paused(atMs: atMs)), needsBiometric: false, notes: [note])
    }

    public func planResumeEverything() -> OwnerChange {
        guard pause.isPaused else {
            return .none(self)
        }
        let note = OwnerAuditNote(action: .accessResume, detail: "Everything")
        return OwnerChange(before: self, after: with(pause: .on), needsBiometric: true, notes: [note])
    }

    public func planAgentPause(_ isPaused: Bool, connectionId: String, name: String, atMs: Int64) -> OwnerChange {
        guard let agent = findAgent(connectionId), agent.pause.isPaused != isPaused else {
            return .none(self)
        }
        let pause: OwnerPause = isPaused ? .paused(atMs: atMs) : .on
        let note = OwnerAuditNote(action: isPaused ? .agentPause : .agentResume, detail: name)
        return OwnerChange(
            before: self,
            after: withAgent(connectionId, agent.with(pause: pause)),
            needsBiometric: !isPaused,
            notes: [note]
        )
    }

    public func planSignIn(
        connectionId: String,
        name: String,
        access: AgentAccess,
        turningOn requested: Set<IosAbility> = []
    ) -> OwnerChange {
        let turnedOn = requested.subtracting(deviceAbilities).subtracting([.health])
        let phoneNotes = turnedOn.sorted { $0.key < $1.key }.map(buildTurnedOnNote)
        let ready = with(hasFinishedWelcome: true, deviceAbilities: deviceAbilities.union(turnedOn))
        let access = access.with(pause: findAgent(connectionId)?.pause)
        let modeNote = OwnerAuditNote(action: .modeSet, detail: "\(name): \(access.record.view.label)")
        let abilityNotes = access.abilities.sorted { $0.key < $1.key }.map {
            OwnerAuditNote(action: .abilityOn, detail: "\(name): \($0.label)")
        }
        return OwnerChange(
            before: self,
            after: ready.withAgent(connectionId, access),
            needsBiometric: true,
            notes: phoneNotes + [modeNote] + abilityNotes
        )
    }

    private func buildTurnedOnNote(_ ability: IosAbility) -> OwnerAuditNote {
        OwnerAuditNote(action: .abilityOn, detail: "This phone: \(ability.label)")
    }

    public func planDisconnect(connectionId: String, name: String) -> OwnerChange {
        guard findAgent(connectionId) != nil else {
            return .none(self)
        }
        var remaining = agents
        remaining[connectionId] = nil
        let note = OwnerAuditNote(action: .revoke, detail: name)
        return OwnerChange(before: self, after: with(agents: remaining), needsBiometric: false, notes: [note])
    }

    public func planRemoved(connectionIds: [String]) -> OwnerChange {
        let remaining = agents.filter { !connectionIds.contains($0.key) }
        guard remaining.count < agents.count else {
            return .none(self)
        }
        return OwnerChange(before: self, after: with(agents: remaining), needsBiometric: false, notes: [])
    }

    private func withAgent(_ connectionId: String, _ access: AgentAccess) -> OwnerState {
        var updated = agents
        updated[connectionId] = access
        return with(agents: updated)
    }
}

extension OwnerState {
    public func planPermissionRequest(
        _ abilities: [IosAbility],
        connectionId: String,
        agentNames: [String: String],
        atMs: Int64
    ) -> OwnerChange {
        abilities.reduce(.none(self)) { change, ability in
            let next = change.after.planRequested(ability, connectionId: connectionId, agentNames: agentNames, atMs: atMs)
            return OwnerChange(
                before: self,
                after: next.after,
                needsBiometric: change.needsBiometric || next.needsBiometric,
                notes: change.notes + next.notes
            )
        }
    }

    private func planRequested(
        _ ability: IosAbility,
        connectionId: String,
        agentNames: [String: String],
        atMs: Int64
    ) -> OwnerChange {
        guard !usableDeviceAbilities.contains(ability) else {
            return planAgentAbility(ability, isOn: true, connectionId: connectionId, name: agentNames[connectionId] ?? "")
        }
        let shares = agentNames.sorted { $0.key < $1.key }.map {
            AgentShare(connectionId: $0.key, name: $0.value, isOn: $0.key == connectionId)
        }
        return ability == .health ? planHealthConsent(atMs: atMs, shares: shares) : planShare(ability, with: shares)
    }
}
