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
        while case .waiting(let checkAgainInMs) = findCompletion(of: approved) {
            do {
                try await Task.sleep(for: .milliseconds(checkAgainInMs))
            } catch {
                return
            }
        }
        checkSignInCompletion()
        if findCompletion(of: approved) == .unfinished {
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

    private func findCompletion(of approved: ApprovedSignIn) -> SignInCompletion {
        SignInCompletion.decide(
            isSignedIn: approved.approval.isSignedIn(oauthStore.findConnection(id: approved.connectionId)),
            approvedAtMs: approved.approval.atMs,
            nowMs: clock.nowMs()
        )
    }
}
