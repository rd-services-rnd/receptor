import ReceptorCore
import SwiftUI

extension EnvironmentValues {
    @Entry var openAccess: OpenAccessRound?
}

@MainActor
final class OpenAccessRound {
    private let model: OwnerModel
    private let store: VersionedFileStore<OpenAccessAsks>
    private let isScreenBusy: @MainActor () -> Bool
    private var isRunning = false

    init(
        model: OwnerModel,
        store: VersionedFileStore<OpenAccessAsks>,
        isScreenBusy: @escaping @MainActor () -> Bool
    ) {
        self.model = model
        self.store = store
        self.isScreenBusy = isScreenBusy
        model.onAbilitiesTurnedOn = { [weak self] in self?.forget($0) }
    }

    func hasAsked(_ ability: IosAbility) -> Bool {
        store.find().hasAsked(ability)
    }

    func runSoon() {
        Task { await run() }
    }

    func run() async {
        guard !isRunning else {
            return
        }
        isRunning = true
        defer { isRunning = false }
        var left = AbilityGroup.ordered
        while await findNext(in: left) != nil,
              await model.accessAsker.waitUntilActive(),
              let ability = await findNext(in: left) {
            left.removeAll { $0 == ability }
            let verdict = await model.accessAsker.askIfNeverAsked(ability)
            save { $0.adding(ability, verdict: verdict) }
        }
    }

    private var isBusy: Bool {
        model.pendingAsk != nil || model.pendingSignIn != nil || model.isTurningOnAbilities || isScreenBusy()
    }

    private func findNext(in order: [IosAbility]) async -> IosAbility? {
        var accesses: [IosAbility: IosAccess] = [:]
        for ability in order where model.state.usableDeviceAbilities.contains(ability) {
            accesses[ability] = await model.accessAsker.findAccess(ability)
        }
        return store.find().findNext(in: order, state: model.state, isBusy: isBusy, accesses: accesses)
    }

    private func forget(_ abilities: Set<IosAbility>) {
        save { $0.removing(abilities) }
    }

    private func save(_ plan: (OpenAccessAsks) -> OpenAccessAsks) {
        _ = store.change { (next: plan($0), answer: ()) }
    }
}
