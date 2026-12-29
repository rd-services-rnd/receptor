import Foundation
import ReceptorCore

struct AgentSummary: Identifiable, Sendable, Equatable {
    let id: String
    let name: String
    let savedName: String
    let clientName: String
    let clientHost: String
    let signIn: AgentSignIn
    let connectedAtMs: Int64
    let lastUsedAtMs: Int64?
    let access: AgentAccess

    var modeLabel: String {
        access.record.view.label
    }

    var latestAtMs: Int64 {
        lastUsedAtMs ?? connectedAtMs
    }

    func buildLatest(usedWord: String = "Used", nowMs: Int64) -> String {
        "\(lastUsedAtMs == nil ? "Connected" : usedWord) \(TimeText.buildAgo(latestAtMs, nowMs: nowMs))"
    }

    static func build(connection: Connection, access: AgentAccess, signIn: AgentSignIn) -> AgentSummary {
        let receiver = OAuthUriInput.parse(connection.redirectUri, recordInputFailure: AppLog.failureRecorder).receiver
        return AgentSummary(
            id: connection.id,
            name: RequestText.toVisibleLine(connection.name),
            savedName: connection.name,
            clientName: connection.clientName,
            clientHost: RequestText.toVisibleLine(receiver ?? connection.clientName),
            signIn: signIn,
            connectedAtMs: connection.createdAt,
            lastUsedAtMs: connection.usedAt,
            access: access
        )
    }
}
