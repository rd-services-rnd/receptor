import ReceptorCore
import SwiftUI

struct AgentRow: View {
    let agent: AgentSummary
    let isPausedEverywhere: Bool
    let nowMs: Int64

    var body: some View {
        TwoLineText(title: agent.name, detail: status)
    }

    private var status: String {
        switch agent.signIn {
        case .signedOut: return "Signed out · \(agent.modeLabel)"
        case .paused: return "Paused · \(agent.modeLabel)"
        case .active:
            let use = isPausedEverywhere ? "Connection kept" : "Used \(TimeText.buildAgo(agent.lastUsedAtMs, nowMs: nowMs))"
            return "\(agent.modeLabel) · \(use)"
        }
    }
}
