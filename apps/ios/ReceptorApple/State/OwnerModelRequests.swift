import Foundation
import ReceptorCore
import ReceptorProtocol

extension OwnerModel {
    func setPairingApp(_ app: ConnectApp?, reconnecting id: String? = nil) {
        reconnectingId = app == nil ? nil : id
        if pairingApp == nil, app != nil { pairing?.hold() }
        if pairingApp != nil, app == nil { pairing?.release() }
        if pairingApp != app { unfinishedSignIn = nil }
        pairingApp = app
    }

    func showSignIn(_ pending: PendingAuthorization) {
        expireSignInIfNeeded()
        pendingApp = pending.isStartedHere ? phoneAsk?.app : pairingApp.flatMap { $0.matches(pending) ? $0 : nil }
        let reconnecting = pendingApp == nil ? nil : reconnectingId.flatMap { oauthStore.findConnection(id: $0) }
        pendingTarget = .forApproval(reconnecting: reconnecting, clientName: pending.clientName)
        if reconnectingId != nil, pendingTarget == .newAgent { pendingApp = nil }
        pendingSignIn = pending
        unfinishedSignIn = nil
        if let question = pending.addPhoneQuestion {
            recordPhoneRequest(question, outcome: AuditLog.okOutcome)
        }
        expireSignInIfNeeded()
    }

    func expireSignInIfNeeded() {
        guard let pending = pendingSignIn, clock.nowMs() >= pending.deadlineMs else { return }
        finishSignIn(pending, answer: .noAnswer)
        refresh()
    }

    private func recordPhoneRequest(_ detail: String, outcome: String) {
        audit.record(
            actor: OwnerAuditAction.ownerActor,
            action: OwnerAuditAction.confirm.key,
            detail: detail.replacingOccurrences(of: ActivityLine.answerSeparator, with: " "),
            outcome: outcome
        )
    }

    private func finishSignIn(_ pending: PendingAuthorization, answer: CommandAskAnswer) {
        guard pendingSignIn?.id == pending.id else { return }
        pendingSignIn = nil
        if let phone = pending.phoneName {
            let detail = answer == .approved
                ? "Approved adding \(phone) to \(pending.clientName)"
                : "Add \(phone) to \(pending.clientName)"
            recordPhoneRequest(detail, outcome: answer.auditOutcome)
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
        expireSignInIfNeeded()
        guard let pending = pendingSignIn, pending.id == id, let authority else {
            return .notProven(.failed)
        }
        let outcome = await biometric.ask(reason: OwnerReasons.connect(pending.clientName))
        guard outcome == .approved else {
            return .notProven(outcome)
        }
        expireSignInIfNeeded()
        guard pendingSignIn?.id == pending.id else { return .notProven(.failed) }
        let access = AgentAccess.buildAtSignIn(mode: mode, abilities: abilities.intersection(state.usableDeviceAbilities.union(newAbilities)))
        let question = setupProgress.question
        let earlierAgents = Set(agents.map(\.id))
        let store = ownerStore
        var notes: [OwnerAuditNote] = []
        let connection = authority.decide(
            pendingId: pending.id, approve: true, name: pending.clientName, target: pendingTarget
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
        finishSignIn(pending, answer: connection == nil ? .declined : .approved)
        refresh()
        guard let connection, !notes.isEmpty else {
            AppLog.record(.signInNotDecided)
            return .notProven(.failed)
        }
        approvedSignIn = ApprovedSignIn(
            pendingId: pending.id,
            connectionId: connection.id,
            grant: connection.grant,
            app: pendingApp,
            approvedAtMs: clock.nowMs(),
            question: question,
            isStartedHere: pending.isStartedHere,
            isQuestionWaiting: !earlierAgents.contains(connection.id)
        )
        checkSignInCompletion()
        return .proven
    }

    func declineSignIn(id: String) {
        expireSignInIfNeeded()
        guard let pending = pendingSignIn, pending.id == id else {
            return
        }
        authority?.decide(pendingId: pending.id, approve: false)
        finishSignIn(pending, answer: .declined)
        refresh()
    }

    func ask(_ request: CommandAsk) async -> CommandAskAnswer {
        if pendingAsk != nil {
            return .busy
        }
        RequestHistory.current?.work(.waitingForApproval)
        defer { RequestHistory.current?.work(.running) }
        pendingAsk = request
        let waitMs = max(0, request.expiresAtMs - clock.nowMs())
        Task { [weak self] in
            await Self.waitIgnoringCancellation(ms: waitMs)
            self?.finishAsk(id: request.id, answer: .noAnswer)
        }
        return await withCheckedContinuation { continuation in
            askWaiters[request.id] = continuation
        }
    }

    @discardableResult
    func approvePendingAsk(id: String) async -> OwnerProof {
        guard let request = pendingAsk, request.id == id else {
            return .notProven(.failed)
        }
        let outcome = await biometric.ask(reason: OwnerReasons.approveRequest)
        guard outcome == .approved else {
            return .notProven(outcome)
        }
        guard clock.nowMs() < request.expiresAtMs else {
            finishAsk(id: request.id, answer: .noAnswer)
            return .notProven(.failed)
        }
        guard pendingAsk?.id == request.id, !state.pause.isPaused else {
            return .notProven(.failed)
        }
        finishAsk(id: request.id, answer: .approved)
        return .proven
    }

    func declinePendingAsk(id: String) {
        finishAsk(id: id, answer: .declined)
    }

    private static func waitIgnoringCancellation(ms: Int64) async {
        do {
            try await Task.sleep(for: .milliseconds(ms))
        } catch {
            return
        }
    }

    private func finishAsk(id: String, answer: CommandAskAnswer) {
        guard let waiter = askWaiters.removeValue(forKey: id) else {
            return
        }
        if let request = pendingAsk, request.id == id {
            pendingAsk = nil
            recordAnswer(request, answer: answer)
        }
        waiter.resume(returning: answer)
        refresh()
    }

    private func recordAnswer(_ request: CommandAsk, answer: CommandAskAnswer) {
        audit.record(
            actor: OwnerAuditAction.ownerActor,
            action: OwnerAuditAction.confirm.key,
            detail: String(request.auditDetail.prefix(request.auditLimit)),
            outcome: answer.auditOutcome
        )
    }
}

extension PendingAuthorization {
    @MainActor
    var facts: SignInFacts {
        SignInFacts(self)
    }

    var addPhoneQuestion: String? {
        phoneName.map { "Add \($0) to \(clientName)?" }
    }
}
