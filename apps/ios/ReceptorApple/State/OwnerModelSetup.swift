import ReceptorCore

extension OwnerModel {
    var setupProgress: SetupProgress {
        state.isSetUp ? .empty : setup
    }

    func loadSetup() {
        setup = setupStore?.find() ?? .empty
        saveSetup(setup.upgrading(isSetUp: state.isSetUp))
    }

    func startSetup(_ question: SetupQuestion?) {
        saveSetup(.start(question))
    }

    func chooseSetupApp(_ app: ConnectApp) {
        guard !state.isSetUp else { return }
        saveSetup(setup.choosing(app))
    }

    func finishQuestion() {
        saveSetup(.empty)
        approvedSignIn?.isQuestionWaiting = false
    }

    func buildFirstQuestion(for app: ConnectApp) -> SignInResult? {
        agents.last { $0.signIn == .active && ConnectApp.find(clientName: $0.clientName) == app }
            .flatMap { SignInResult(agent: $0, question: setup.question) }
    }

    var hasAnsweredAnAgent: Bool {
        activity.contains { ActivityEntries.isAnswer($0) && findAgent($0.actor) != nil }
    }

    var firstQuestion: SignInResult? {
        guard !state.pause.isPaused, let setup = waitingSetup, let agent = agents.first(where: { $0.signIn == .active }) else {
            return nil
        }
        return SignInResult(agent: agent, question: setup.question)
    }

    var waitingSetup: SetupProgress? {
        guard state.isSetUp, !hasAnsweredAnAgent, setup.isStarted else { return nil }
        return setup
    }

    func forgetSetupOnceAnswered() {
        guard hasAnsweredAnAgent else {
            return
        }
        saveSetup(.empty)
    }

    private func saveSetup(_ progress: SetupProgress) {
        guard progress != setup else {
            return
        }
        setup = progress
        _ = setupStore?.save(progress)
    }
}
