import ReceptorCore

struct UsableAbilities: Sendable {
    let readOwnerState: @Sendable () -> OwnerState
    let accessSources: [IosAbility: any IosAccessSource]

    func refresh() async {
        await accessSources[.agentNotifications]?.refresh()
    }

    func isOnThisPhone(_ ability: IosAbility) -> Bool {
        findAccess(ability) != .notOnDevice
    }

    func canUse(_ connectionId: String, _ ability: IosAbility) -> Bool {
        let state = readOwnerState()
        return state.usableDeviceAbilities.contains(ability)
            && state.findAgent(connectionId)?.abilities.contains(ability) == true
            && IosAccessVerdict.decide(findAccess(ability)) == .allowed
    }

    private func findAccess(_ ability: IosAbility) -> IosAccess {
        accessSources[ability]?.findAccess() ?? .notOnDevice
    }
}
