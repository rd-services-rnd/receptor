import ReceptorCore

extension AppAssembly {
    nonisolated static func showUseOnCard(ability: IosAbility?, connectionId: String) {
        Task { @MainActor in
            guard let current else {
                return
            }
            await current.wakeCards.showUse(agentName: current.model.findAgentName(actor: connectionId), ability: ability)
        }
    }
}
