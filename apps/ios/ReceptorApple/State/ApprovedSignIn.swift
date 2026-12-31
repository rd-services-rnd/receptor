import ReceptorCore

struct ApprovedSignIn: Equatable {
    let pendingId: String
    let connectionId: String
    let grant: String
    let app: ConnectApp?
    let approvedAtMs: Int64
    var question: SetupQuestion?
    var isStartedHere = false
    var isQuestionWaiting = true

    func isComplete(_ connection: Connection?) -> Bool {
        connection?.id == connectionId && connection?.grant == grant && connection?.signedInAt != nil
    }
}

extension OwnerModel {
    func checkSignInCompletion() {
        guard let approval = approvedSignIn, redeemedSignIn != approval.pendingId,
              findCompletion(of: approval) == .finished else { return }
        refresh()
        unfinishedSignIn = nil
        redeemedSignIn = approval.pendingId
        guard !approval.isStartedHere else { return }
        finishSetup(with: approval.connectionId)
    }

    func waitForSignInCompletion() async {
        guard let approval = approvedSignIn else { return }
        while case .waiting(let checkAgainInMs) = findCompletion(of: approval) {
            do {
                try await Task.sleep(for: .milliseconds(checkAgainInMs))
            } catch {
                return
            }
        }
        checkSignInCompletion()
        if findCompletion(of: approval) == .unfinished {
            unfinishedSignIn = approval.pendingId
        }
    }

    func forgetUnusedAddition() {
        guard let approval = approvedSignIn, approval.isStartedHere,
              let connection = oauthStore.findConnection(id: approval.connectionId), connection.grant == approval.grant else { return }
        authority?.revoke(connectionId: connection.id)
        approvedSignIn = nil
        refresh()
    }

    func isUnfinished(for app: ConnectApp) -> Bool {
        guard let approval = approvedSignIn else { return false }
        return approval.app == app && unfinishedSignIn == approval.pendingId
    }

    func isFinishing(for app: ConnectApp) -> Bool {
        guard let approval = approvedSignIn else { return false }
        return approval.app == app && ![redeemedSignIn, unfinishedSignIn].contains(approval.pendingId)
    }

    private func findCompletion(of approval: ApprovedSignIn) -> SignInCompletion {
        SignInCompletion.decide(
            isSignedIn: approval.isComplete(oauthStore.findConnection(id: approval.connectionId)),
            approvedAtMs: approval.approvedAtMs,
            nowMs: clock.nowMs()
        )
    }
}
