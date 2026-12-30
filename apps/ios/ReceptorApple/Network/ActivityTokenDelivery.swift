import Foundation
import ReceptorCore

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

    static let resendAfterMs: Int64 = 3_600_000

    private let registrar: PushTokenRegistrar
    private let clock: any Clock
    private var pending: Task<Void, Never>?
    private var wanted: ActivityRegistration?
    private var isRelayTooOld = false
    private var confirmedAtMs: Int64 = 0
    private(set) var confirmed: ActivityRegistration?

    init(registrar: PushTokenRegistrar, clock: any Clock = SystemClock()) {
        self.registrar = registrar
        self.clock = clock
    }

    func send(_ registration: ActivityRegistration, at moment: Moment) async {
        wanted = registration
        let previous = pending
        let delivery = Task {
            await previous?.value
            guard wanted == registration, shouldSend(registration, at: moment) else { return }
            confirmed = nil
            let isConfirmed = await push(registration)
            if isConfirmed {
                confirmed = registration
                confirmedAtMs = clock.nowMs()
            }
        }
        pending = delivery
        await delivery.value
    }

    private func shouldSend(_ registration: ActivityRegistration, at moment: Moment) -> Bool {
        guard confirmed == registration else {
            return !(isRelayTooOld && moment == .linked)
        }
        return moment == .opened && registration != .withdrawn && clock.nowMs() - confirmedAtMs > Self.resendAfterMs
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
