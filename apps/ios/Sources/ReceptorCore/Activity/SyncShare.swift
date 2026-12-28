import Foundation

public enum SyncShare: CaseIterable, Sendable, Equatable {
    case actionAndTime
    case detail
    case command

    private static let detailActions: Set<String> = Set(
        [
            OwnerAuditAction.modeSet, .connectionRename, .revoke,
            .accessPause, .accessResume, .agentPause, .agentResume,
            .signInEnded, .remotePause, .remotePauseAgent, .remoteRevoke, .remoteDisconnectAll,
        ].map(\.key)
    )
    private static let commandActions: Set<String> = [OwnerAuditAction.cmd.key]

    public static func find(action: String) -> SyncShare {
        if detailActions.contains(action) {
            return .detail
        }
        if commandActions.contains(action) {
            return .command
        }
        return .actionAndTime
    }
}
