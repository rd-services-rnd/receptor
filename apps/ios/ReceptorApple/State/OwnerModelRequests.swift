import Foundation
import ReceptorCore
import ReceptorProtocol

extension OwnerModel {
    func endWaitingRequests() {
        cameraPreview?.cancel()
        if let request = pendingAsk { declinePendingAsk(id: request.id) }
        for signIn in openSignIns { declineSignIn(id: signIn.pending.id) }
        shownSignIn = nil
    }

    func ask(_ request: CommandAsk) async -> CommandAskAnswer {
        guard !isBlocked() else { return .declined }
        if pendingAsk != nil {
            return .busy
        }
        if request.command != .camPhoto { cameraPreview?.cancel() }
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
        guard !isBlocked(), pendingAsk?.id == request.id, !state.pause.isPaused else {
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
            if answer != .approved, let ticket = request.cameraTicket {
                cameraPreview?.cancel(ticket)
            }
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
