import Foundation

enum ActivityRegistration: Equatable {
    case token(Data)
    case withdrawn
}

struct LiveActivityFacts: Equatable {
    var startToken: Data?
    var isAllowed: Bool?

    var wantedRegistration: ActivityRegistration? {
        isAllowed == false ? .withdrawn : startToken.map(ActivityRegistration.token)
    }
}

@MainActor
final class ActivityTokenDelivery {
    enum Moment {
        case changed
        case linked
        case opened
    }

    private let registrar: PushTokenRegistrar
    private var pending: Task<Void, Never>?
    private var wanted: ActivityRegistration?
    private var isRelayTooOld = false
    private(set) var confirmed: ActivityRegistration?

    init(registrar: PushTokenRegistrar) {
        self.registrar = registrar
    }

    func send(_ registration: ActivityRegistration, at moment: Moment) async {
        wanted = registration
        let previous = pending
        let delivery = Task {
            await previous?.value
            guard wanted == registration, confirmed != registration, !(isRelayTooOld && moment == .linked) else { return }
            confirmed = nil
            let isConfirmed = await push(registration)
            if isConfirmed { confirmed = registration }
        }
        pending = delivery
        await delivery.value
    }

    private func push(_ registration: ActivityRegistration) async -> Bool {
        let missing = HttpNames.Status.notFound
        switch registration {
        case .token(let token):
            let outcome = await registrar.send(token)
            isRelayTooOld = outcome == .refused(status: missing)
            return outcome == .registered
        case .withdrawn:
            let outcome = await registrar.delete()
            isRelayTooOld = outcome == .refused(status: missing)
            return outcome == .deleted
        }
    }
}
