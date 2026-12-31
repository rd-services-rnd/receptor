import ReceptorCore

struct ApprovedSignIn: Equatable {
    let pendingId: String
    let approval: SetupRequest.Approval
    var question: SetupQuestion?
    var isStartedHere = false
    var isQuestionWaiting = true

    var connectionId: String {
        approval.connectionId
    }
}

extension OwnerModel {
    func checkSignInCompletion() {
        guard let approved = approvedSignIn, redeemedSignIn != approved.pendingId,
              findCompletion(of: approved) == .finished else { return }
        refresh()
        unfinishedSignIn = nil
        redeemedSignIn = approved.pendingId
        finishWelcomeOnceConnected()
        guard !approved.isStartedHere else { return }
        finishSetup(with: approved.connectionId)
    }

    func waitForSignInCompletion() async {
        guard let approved = approvedSignIn else { return }
        let returnedAtMs = clock.nowMs()
        while case .waiting(let checkAgainInMs) = findCompletion(of: approved, returnedAtMs: returnedAtMs) {
            do {
                try await Task.sleep(for: .milliseconds(checkAgainInMs))
            } catch {
                return
            }
        }
        checkSignInCompletion()
        if !Task.isCancelled, findCompletion(of: approved, returnedAtMs: returnedAtMs) == .unfinished {
            unfinishedSignIn = approved.pendingId
            changeSetupRequest(approved.pendingId) { $0.ending(.notFinished) }
        }
    }

    func markThisPhoneAdded() {
        guard let approved = approvedSignIn, approved.isStartedHere,
              let ref = oauthStore.findConnection(id: approved.connectionId)?.hostedRef else { return }
        markConnectionReady(ref)
    }

    func forgetUnusedAddition() {
        guard let approved = approvedSignIn, approved.isStartedHere,
              let connection = oauthStore.findConnection(id: approved.connectionId),
              connection.grant == approved.approval.grant else { return }
        authority?.revoke(connectionId: connection.id)
        approvedSignIn = nil
        refresh()
    }

    func isStillConnecting(_ connectionId: String) -> Bool {
        guard let approved = approvedSignIn, approved.connectionId == connectionId else { return false }
        return findProgress(of: approved) != .connected
    }

    private func findProgress(of approved: ApprovedSignIn) -> SignInProgress {
        readyConnections.findProgress(
            of: approved.approval,
            connection: oauthStore.findConnection(id: approved.connectionId),
            addsThisPhone: approved.isStartedHere
        )
    }

    private func findCompletion(of approved: ApprovedSignIn, returnedAtMs: Int64? = nil) -> SignInCompletion {
        let nowMs = clock.nowMs()
        return SignInCompletion.decide(
            findProgress(of: approved),
            approvedAtMs: approved.approval.atMs,
            returnedAtMs: returnedAtMs ?? nowMs,
            nowMs: nowMs
        )
    }
}
