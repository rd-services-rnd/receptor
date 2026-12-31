import Observation
import ReceptorCore

@MainActor
@Observable
final class SetupModel {
    private(set) var isLoaded = false
    @ObservationIgnored private let owner: OwnerModel
    @ObservationIgnored private let address: AddressModel
    @ObservationIgnored private let consent: SharingConsent
    @ObservationIgnored private let problems: OwnerProblems

    init(owner: OwnerModel, address: AddressModel, consent: SharingConsent, problems: OwnerProblems) {
        self.owner = owner
        self.address = address
        self.consent = consent
        self.problems = problems
    }

    var facts: SetupFacts? {
        owner.shownSetup.map { attempt in
            SetupFacts(
                attempt: attempt,
                progress: address.progress,
                isPaused: address.isPaused,
                isSharingAllowed: consent.choice == .allow,
                areNoticesUndecided: problems.isNoticesOfferDue
            )
        }
    }

    var isFirstLaunch: Bool {
        owner.shownSetup?.start == .firstLaunch
    }

    var pushedStops: [Int] {
        guard let stops = facts?.stops else { return [] }
        return isFirstLaunch ? Array(stops.dropFirst()) : stops
    }

    var isConnecting: Bool {
        guard let facts, case .connect = SetupPage.decide(facts) else { return false }
        return true
    }

    func findFacts(at stop: Int) -> SetupFacts? {
        guard let facts, facts.stops.contains(stop) else { return nil }
        return facts.keeping(stop)
    }

    func load() async {
        await address.refresh()
        if problems.noticePermission == nil {
            await problems.check()
        }
        isLoaded = true
    }

    func change(_ change: (SetupAttempt) -> SetupAttempt) {
        guard let attempt = owner.shownSetup else { return }
        owner.changeSetup(change(attempt))
    }

    func keepPushed(_ count: Int) {
        guard let facts, let first = pushedStops.first, count < pushedStops.count else { return }
        guard let earlier = facts.goingBack(to: first + count - 1) else {
            owner.leaveSetup()
            return
        }
        owner.changeSetup(earlier)
    }
}
