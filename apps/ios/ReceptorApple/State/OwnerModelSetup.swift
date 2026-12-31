import ReceptorCore

extension OwnerModel {
    var shownSetup: SetupAttempt? {
        setupPlace.findShownAttempt(isSetUp: state.isSetUp)
    }

    func loadSetup() {
        setupPlace = setupStore?.find() ?? .empty
        approvedSignIn = findSavedApproval()
        finishWelcomeOnceConnected()
        let checked = setupPlace.checkingRequest(findConnection: { oauthStore.findConnection(id: $0) }, nowMs: clock.nowMs())
        saveSetup(checked.settling(isSetUp: state.isSetUp, agents: listSetupAgents()))
        approvedSignIn = findSavedApproval()
    }

    private func findSavedApproval() -> ApprovedSignIn? {
        setupPlace.attempt?.request.flatMap { request in
            request.approval.map {
                ApprovedSignIn(
                    pendingId: request.id, approval: $0, question: setupPlace.attempt?.question, isStartedHere: request.addsThisPhone
                )
            }
        }
    }

    func finishWelcomeOnceConnected() {
        guard !state.hasFinishedWelcome, listSetupAgents().contains(where: \.isSignedIn),
              ownerStore.save(state.with(hasFinishedWelcome: true)) else { return }
        refresh()
    }

    func askForSetup(_ request: SetupRequest) {
        saveSetup(setupPlace.asking(request))
    }

    func forgetSetupRequest() {
        saveSetup(setupPlace.asking(nil))
    }

    func changeSetupRequest(_ id: String, _ change: (SetupRequest) -> SetupRequest) {
        saveSetup(setupPlace.changingRequest(id, change))
    }

    func changeSetup(_ attempt: SetupAttempt) {
        saveSetup(setupPlace.opening(attempt))
    }

    func continueSetup() {
        saveSetup(setupPlace.continuing())
    }

    func returnToSetup() {
        guard shownSetup == nil else { return }
        setupPlace.laterAttempt == nil ? changeSetup(.home) : continueSetup()
    }

    func chooseAnotherApp() {
        saveSetup(setupPlace.choosingApp())
    }

    func stopPickingPhone() {
        guard let attempt = shownSetup, attempt.isPickingPhone else { return }
        changeSetup(attempt.undoing(.replacePhone))
    }

    func connectAgain(_ agent: AgentSummary) {
        changeSetup(.reconnect(agentId: agent.id, app: .find(clientName: agent.clientName)))
    }

    func finishSetupLater() {
        saveSetup(setupPlace.puttingOff())
    }

    func leaveSetup() {
        saveSetup(setupPlace.leaving())
    }

    func findSetup(for pending: PendingAuthorization) -> SetupAttempt? {
        setupPlace.attempt.flatMap { $0.isFor(clientName: pending.clientName) ? $0 : nil }
    }

    func finishSetup(with connectionId: String) {
        guard let attempt = setupPlace.attempt, let agent = findAgent(connectionId), attempt.isFor(clientName: agent.clientName) else {
            return
        }
        let isShown = shownSetup != nil
        saveSetup(setupPlace.finishing(connectionId: connectionId))
        guard isShown, let result = SignInResult(agent: agent, question: findSavedQuestion(connectionId)) else { return }
        onSetupFinished?(result)
    }

    func finishSetup(with app: ConnectApp) {
        refreshAgents()
        guard setupPlace.attempt?.app == app, setupPlace.attempt?.isReconnecting == false,
              let agent = agents.first(where: { $0.signIn == .active && ConnectApp.find(clientName: $0.clientName) == app }) else { return }
        finishSetup(with: agent.id)
    }

    func finishQuestion(of connectionId: String) {
        saveSetup(setupPlace.forgettingQuestion(of: connectionId))
        guard approvedSignIn?.connectionId == connectionId else { return }
        approvedSignIn?.isQuestionWaiting = false
    }

    var hasAnsweredAnAgent: Bool {
        activity.contains { ActivityEntries.isAnswer($0) && findAgent($0.actor) != nil }
    }

    var firstQuestion: SignInResult? {
        guard !state.pause.isPaused, let waiting = setupPlace.waitingQuestion,
              let agent = findAgent(waiting.connectionId), agent.signIn == .active else { return nil }
        return SignInResult(agent: agent, question: waiting.question)
    }

    var setupToContinue: SetupAttempt? {
        setupPlace.findAttemptToContinue(waitingClients: openSignIns.map(\.pending.clientName))
    }

    func isOneOfSeveralApps(_ connectionId: String) -> Bool {
        agents.contains { $0.id != connectionId } || setupPlace.isSettingUp(besides: connectionId)
    }

    func findSavedQuestion(_ connectionId: String) -> SetupQuestion? {
        setupPlace.waitingQuestion.flatMap { $0.connectionId == connectionId ? $0.question : nil }
    }

    func forgetSetupOnceAnswered() {
        guard let waiting = setupPlace.waitingQuestion,
              activity.contains(where: { ActivityEntries.isAnswer($0) && $0.actor == waiting.connectionId }) else { return }
        saveSetup(setupPlace.forgettingQuestion(of: waiting.connectionId))
    }

    private func listSetupAgents() -> [SetupAgent] {
        agents.map { agent in
            SetupAgent(
                connectionId: agent.id,
                app: .find(clientName: agent.clientName),
                isSignedIn: oauthStore.findConnection(id: agent.id)?.signedInAt != nil && !isStillConnecting(agent.id)
            )
        }
    }

    private func saveSetup(_ next: SetupPlace) {
        guard next != setupPlace else { return }
        setupPlace = next
        _ = setupStore?.save(next)
    }
}
