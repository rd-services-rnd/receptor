import ReceptorCore

extension OwnerModel {
    var setupProgress: SetupProgress {
        guard !state.isSetUp else {
            return .empty
        }
        return setupStore?.find() ?? .empty
    }

    func startSetup(_ question: SetupQuestion?) {
        saveSetup(.start(question))
    }

    func chooseSetupApp(_ app: ConnectApp) {
        saveSetup(setupProgress.choosing(app))
    }

    func buildFirstQuestion(for app: ConnectApp) -> SignInResult? {
        agents.last { $0.signIn == .active && ConnectApp.find(clientName: $0.clientName) == app }
            .flatMap { SignInResult(agent: $0, question: setupStore?.find().question) }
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
        guard state.isSetUp, !hasAnsweredAnAgent, let setup = setupStore?.find(), setup.isStarted else { return nil }
        return setup
    }

    func forgetSetupOnceAnswered() {
        guard hasAnsweredAnAgent, setupStore?.find().isStarted == true else {
            return
        }
        _ = setupStore?.save(.empty)
    }

    private func saveSetup(_ progress: SetupProgress) {
        guard progress != setupProgress else {
            return
        }
        _ = setupStore?.save(progress)
    }
}
