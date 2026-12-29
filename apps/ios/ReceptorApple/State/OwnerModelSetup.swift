import ReceptorCore

extension OwnerModel {
    var setupProgress: SetupProgress {
        guard !state.hasFinishedWelcome else {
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

    private func saveSetup(_ progress: SetupProgress) {
        guard progress != setupProgress else {
            return
        }
        _ = setupStore?.save(progress)
    }
}
