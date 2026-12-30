import ReceptorCore

struct ApprovedSignIn: Equatable {
    let pendingId: String
    let connectionId: String
    let grant: String
    let app: ConnectApp?
    let approvedAtMs: Int64
    var question: SetupQuestion?

    func isFor(_ connection: Connection) -> Bool {
        connection.id == connectionId && connection.grant == grant
    }
}

extension OwnerModel {
    func checkSignInCompletion() {
        guard let approval = approvedSignIn, redeemedSignIn != approval.pendingId,
              findCompletion(of: approval) == .finished else { return }
        refresh()
        unfinishedSignIn = nil
        redeemedSignIn = approval.pendingId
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
        endSignInWaitIfUnfinished()
    }

    func endSignInWaitIfUnfinished() {
        guard let approval = approvedSignIn, redeemedSignIn != approval.pendingId,
              findCompletion(of: approval) == .unfinished else { return }
        unfinishedSignIn = approval.pendingId
    }

    func markConnectionReady(_ ref: ConnectionRef) {
        guard authority?.findHostedConnection(ref) != nil else { return }
        readyConnections.insert(ref)
        checkSignInCompletion()
    }

    var finishingAgent: AgentSummary? {
        openApproval.flatMap { findAgent($0.connectionId) }
    }

    private var openApproval: ApprovedSignIn? {
        guard let approval = approvedSignIn, ![redeemedSignIn, unfinishedSignIn].contains(approval.pendingId) else { return nil }
        return approval
    }

    var finishedSignIn: FinishedSignIn? {
        guard let approval = approvedSignIn, redeemedSignIn == approval.pendingId,
              let agent = findAgent(approval.connectionId) else { return nil }
        return FinishedSignIn(id: approval.pendingId, clientName: agent.clientName, pairedApp: approval.app)
    }

    func isUnfinished(for app: ConnectApp) -> Bool {
        guard let approval = approvedSignIn else { return false }
        return approval.app == app && unfinishedSignIn == approval.pendingId
    }

    func isFinishing(for app: ConnectApp) -> Bool {
        openApproval?.app == app
    }

    private func findCompletion(of approval: ApprovedSignIn) -> SignInCompletion {
        let connection = oauthStore.findConnection(id: approval.connectionId).flatMap { approval.isFor($0) ? $0 : nil }
        return SignInCompletion.decide(
            connection?.findHandover(
                ready: readyConnections,
                isActive: authority?.isSignedIn(connectionId: approval.connectionId) ?? false
            ),
            approvedAtMs: approval.approvedAtMs,
            nowMs: clock.nowMs()
        )
    }
}
