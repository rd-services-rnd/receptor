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
        activity.contains { $0.outcome == AuditLog.okOutcome && findAgent($0.actor) != nil }
    }

    private func saveSetup(_ progress: SetupProgress) {
        guard progress != setupProgress else {
            return
        }
        _ = setupStore?.save(progress)
    }
}
