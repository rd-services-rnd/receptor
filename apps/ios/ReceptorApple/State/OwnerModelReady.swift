import ReceptorCore

extension OwnerModel {
    func markConnectionReady(_ ref: ConnectionRef) {
        guard let connection = authority?.findHostedConnection(ref), readyConnections.insert(ref).inserted else { return }
        refreshAgents()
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
