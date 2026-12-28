import Foundation
import ReceptorProtocol

public enum MessagingGate {
    public static func shouldAsk(
        isMessagingAct: Bool,
        agent: AgentSettings,
        isTainted: Bool,
        isMessagingApp: Bool
    ) -> Bool {
        if !isMessagingApp || !isMessagingAct || agent.asksEveryStep {
            return false
        }
        switch agent.messagingApps {
        case .always:
            return true
        case .afterReading:
            return isTainted
        case .never:
            return false
        }
    }
}
