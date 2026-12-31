import ReceptorCore
import UIKit

extension AppAssembly {
    nonisolated static func showUseOnCard(_ use: AgentUse) {
        Task { @MainActor in
            guard let current else {
                return
            }
            await current.show(use)
        }
    }

    private func show(_ use: AgentUse) async {
        let isInBackground = UIApplication.shared.applicationState == .background
        let canNotify = use.canPopUp && isInBackground ? await requestNotifier.canPost() : false
        let agentName = model.findAgentName(actor: use.connectionId)
        let isPopUp = usePopUps.claim(use, hasPlace: wakeCards.isShown || canNotify)
        guard wakeCards.isShown || !isPopUp else {
            await useNotices.show(.build(agentName: agentName, ability: use.ability, deviceName: DeviceWord.model))
            return
        }
        await wakeCards.showUse(agentName: agentName, ability: use.ability, isPopUp: isPopUp)
    }
}
