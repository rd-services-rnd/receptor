import ReceptorCore

extension AppAssembly {
    nonisolated static func showUseOnCard(_ use: AgentUse) {
        Task { @MainActor in
            guard let current else {
                return
            }
            let isPopUp = current.usePopUps.claim(use, isCardShown: current.wakeCards.isShown)
            await current.wakeCards.showUse(
                agentName: current.model.findAgentName(actor: use.connectionId), ability: use.ability, isPopUp: isPopUp
            )
        }
    }
}
