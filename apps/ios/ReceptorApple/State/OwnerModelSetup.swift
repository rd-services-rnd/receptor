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

    var hasAnsweredAnAgent: Bool {
        activity.contains { ActivityEntries.isAnswer($0) && findAgent($0.actor) != nil }
    }

    var firstQuestion: SignInResult? {
        guard state.isSetUp, !state.pause.isPaused, !hasAnsweredAnAgent, let setup = setupStore?.find(), setup.isStarted,
              let agent = agents.first(where: { $0.signIn == .active && $0.id != finishingAgent?.id }) else {
            return nil
        }
        return SignInResult(agent: agent, question: setup.question)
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
