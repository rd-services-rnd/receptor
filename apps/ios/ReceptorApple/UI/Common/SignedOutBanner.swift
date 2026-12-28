import SwiftUI

struct SignedOutBanner: View {
    let agent: AgentSummary
    let onReconnect: () -> Void

    var body: some View {
        ProblemCard(words: .buildSignedOut([agent.name], deviceNoun: DeviceWord.noun), tone: .danger) {
            Button("Reconnect", action: onReconnect)
        }
    }
}
