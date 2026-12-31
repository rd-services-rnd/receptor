import ReceptorCore

extension OwnerModel {
    func handleReadyReport(_ report: ReadyReport) {
        switch report {
        case .ready(let ref): markConnectionReady(ref)
        case .unsupported:
            readyConnections.markUnsupported()
            checkSignInCompletion()
        }
    }

    func markConnectionReady(_ ref: ConnectionRef) {
        guard let connection = authority?.findHostedConnection(ref), readyConnections.insert(ref) else { return }
        refreshAgents()
        checkSignInCompletion()
        guard connection.hasJustSignedIn(nowMs: clock.nowMs()), let question = findWaitingQuestion(connection.id) else { return }
        onAgentReady?(connection.id, question.name)
    }

    func findWaitingQuestion(_ agentId: String) -> SignInResult? {
        guard !state.pause.isPaused, let agent = findAgent(agentId), agent.signIn == .active else { return nil }
        if let approval = approvedSignIn, approval.connectionId == agentId, approval.isQuestionWaiting {
            return SignInResult(agent: agent, question: approval.question)
        }
        return setupPlace.waitingQuestion?.connectionId == agentId
            ? SignInResult(agent: agent, question: findSavedQuestion(agentId))
            : nil
    }
}
