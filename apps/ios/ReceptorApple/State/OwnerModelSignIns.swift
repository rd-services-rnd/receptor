import ReceptorCore
import ReceptorProtocol

extension OwnerModel {
    var pendingSignIn: PendingAuthorization? {
        openSignIns.last?.pending
    }

    var waitingSignIns: [OpenSignIn] {
        shownSignIn == nil ? openSignIns : []
    }

    var soonestSignInDeadlineMs: Int64? {
        openSignIns.map(\.pending.deadlineMs).min()
    }

    func holdPairing(_ isHeld: Bool) {
        isHeld ? pairing?.hold() : pairing?.release()
    }

    func showSignIn(_ pending: PendingAuthorization) {
        cameraPreview?.cancel()
        expireSignIns()
        guard !isBlocked() else {
            authority?.decide(pendingId: pending.id, approve: false)
            return
        }
        let setup = findSetup(for: pending)
        let isForSetup = setup?.app != nil
        let isNextToShow = shownSignIn.map { shown in findOpenSignIn(shown.id)?.isAskedAgain(by: pending) ?? isForSetup } ?? true
        openSignIns.removeAll { $0.isAskedAgain(by: pending) }
        openSignIns.append(buildOpenSignIn(pending, for: setup))
        if let question = pending.addPhoneQuestion {
            recordPhoneRequest(question, outcome: AuditLog.okOutcome)
        }
        if let app = setup?.app {
            returnToSetup()
            askForSetup(.open(
                id: pending.id, app: app, name: pending.facts.clientName, addsThisPhone: pending.isStartedHere
            ))
        }
        if isNextToShow, isForSetup || shownSetup?.app == nil {
            shownSignIn = pending
        }
        expireSignIns()
    }

    private func buildOpenSignIn(_ pending: PendingAuthorization, for setup: SetupAttempt?) -> OpenSignIn {
        let reconnectingId = setup?.app?.matches(pending) == true ? setup?.reconnectingId : nil
        let reconnecting = reconnectingId.flatMap { oauthStore.findConnection(id: $0) }
        return OpenSignIn(pending: pending, target: .forApproval(reconnecting: reconnecting, clientName: pending.clientName))
    }

    func findOpenSignIn(_ id: String) -> OpenSignIn? {
        openSignIns.first { $0.id == id }
    }

    func expireSignIns() {
        let expired = openSignIns.filter { clock.nowMs() >= $0.pending.deadlineMs }
        guard !expired.isEmpty else { return }
        expired.forEach { finishSignIn($0.pending, answer: .noAnswer, ending: .ranOut) }
        refresh()
    }

    func waitForSignInDeadline() async {
        while let deadlineMs = soonestSignInDeadlineMs, !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(max(0, deadlineMs - clock.nowMs())))
            expireSignIns()
        }
    }

    private func recordPhoneRequest(_ detail: String, outcome: String) {
        audit.record(
            actor: OwnerAuditAction.ownerActor,
            action: OwnerAuditAction.confirm.key,
            detail: detail.replacingOccurrences(of: ActivityLine.answerSeparator, with: " "),
            outcome: outcome
        )
    }

    private func finishSignIn(_ pending: PendingAuthorization, answer: CommandAskAnswer, ending: SetupEnding?) {
        guard findOpenSignIn(pending.id) != nil else { return }
        openSignIns.removeAll { $0.id == pending.id }
        if let phone = pending.phoneName {
            let detail = answer == .approved
                ? "Approved adding \(phone) to \(pending.clientName)"
                : "Add \(phone) to \(pending.clientName)"
            recordPhoneRequest(detail, outcome: answer.auditOutcome)
        }
        if let ending {
            changeSetupRequest(pending.id) { $0.ending(ending) }
        }
        if shownSignIn?.id == pending.id, setupPlace.attempt?.request?.id == pending.id {
            shownSignIn = nil
        }
    }

    @discardableResult
    func approveSignIn(
        id: String,
        mode: AgentMode,
        abilities: Set<IosAbility>,
        turningOn newAbility: IosAbility? = nil
    ) async -> OwnerProof {
        guard let newAbility else {
            return await decideSignIn(id: id, mode: mode, abilities: abilities)
        }
        return await turnOn([newAbility]) {
            await decideSignIn(id: id, mode: mode, abilities: abilities, turningOn: [newAbility])
        }
    }

    private func decideSignIn(
        id: String,
        mode: AgentMode,
        abilities: Set<IosAbility>,
        turningOn newAbilities: Set<IosAbility> = []
    ) async -> OwnerProof {
        expireSignIns()
        guard let open = findOpenSignIn(id), let authority else {
            return .notProven(.failed)
        }
        let pending = open.pending
        let outcome = await biometric.ask(reason: OwnerReasons.connect(pending.clientName))
        guard outcome == .approved else {
            return .notProven(outcome)
        }
        expireSignIns()
        guard !isBlocked(), findOpenSignIn(id) != nil else { return .notProven(.failed) }
        let access = AgentAccess.buildAtSignIn(mode: mode, abilities: abilities.intersection(state.usableDeviceAbilities.union(newAbilities)))
        let earlierAgents = Set(agents.map(\.id))
        let store = ownerStore
        var notes: [OwnerAuditNote] = []
        let connection = authority.decide(
            pendingId: id, approve: true, name: pending.clientName, target: open.target
        ) { connection in
            let change = store.find().planSignIn(
                connectionId: connection.id, name: connection.name, access: access, turningOn: newAbilities
            )
            guard store.save(change.after) else { return false }
            notes = change.notes
            return true
        }
        for note in notes {
            audit.record(actor: OwnerAuditAction.ownerActor, action: note.action.key, detail: note.detail, outcome: note.outcome)
        }
        guard let connection, !notes.isEmpty else {
            finishSignIn(pending, answer: .declined, ending: .notFinished)
            refresh()
            AppLog.record(.signInNotDecided)
            return .notProven(.failed)
        }
        let approval = SetupRequest.Approval(connectionId: connection.id, grant: connection.grant, atMs: clock.nowMs())
        approvedSignIn = ApprovedSignIn(
            pendingId: id,
            approval: approval,
            question: findSetup(for: pending)?.question,
            isStartedHere: pending.isStartedHere,
            isQuestionWaiting: !earlierAgents.contains(connection.id)
        )
        changeSetupRequest(id) { $0.approving(approval) }
        finishSignIn(pending, answer: .approved, ending: nil)
        refresh()
        checkSignInCompletion()
        return .proven
    }

    func declineSignIn(id: String, ending: SetupEnding = .refused) {
        expireSignIns()
        guard let pending = findOpenSignIn(id)?.pending else {
            return
        }
        authority?.decide(pendingId: id, approve: false)
        finishSignIn(pending, answer: .declined, ending: ending)
        refresh()
    }
}
