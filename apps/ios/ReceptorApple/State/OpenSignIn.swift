import ReceptorCore

struct OpenSignIn: Identifiable, Equatable {
    let pending: PendingAuthorization
    let target: SignInTarget

    var id: String {
        pending.id
    }

    func isAskedAgain(by next: PendingAuthorization) -> Bool {
        pending.clientName == next.clientName && pending.path == next.path && pending.isStartedHere == next.isStartedHere
    }
}

extension PendingAuthorization {
    @MainActor
    var facts: SignInFacts {
        SignInFacts(self)
    }

    var addPhoneQuestion: String? {
        phoneName.map { "Add \($0) to \(clientName)?" }
    }

    @MainActor
    var waitingTitle: String {
        isStartedHere ? "Add this \(DeviceWord.model) to \(facts.clientName)?" : "\(facts.clientName) is waiting for you"
    }
}
