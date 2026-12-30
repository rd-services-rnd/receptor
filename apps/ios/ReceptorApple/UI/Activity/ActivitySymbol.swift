import ReceptorCore
import ReceptorProtocol

enum ActivitySymbol {
    static let refused = "nosign"
    static let other = "circle"
    static let changes = "square.and.pencil"

    static func build(_ entry: AuditEntry) -> String {
        if let action = OwnerAuditAction(rawValue: entry.action) {
            return build(action, detail: entry.detail)
        }
        if OAuthAuditAction(rawValue: entry.action) != nil {
            return "link"
        }
        if entry.action == McpToolName.view.rawValue {
            return "eye"
        }
        return other
    }

    private static func build(_ action: OwnerAuditAction, detail: String) -> String {
        switch action {
        case .accessPause, .agentPause, .remotePause, .remotePauseAgent: "pause.circle"
        case .accessResume, .agentResume: "play.circle"
        case .modeSet: AppTab.abilities.symbolName
        case .abilityOn, .abilityOff: findAbility(named: detail)?.symbolName ?? AppTab.abilities.symbolName
        case .connectionRename: "pencil"
        case .signInEnded, .revoke, .remoteRevoke, .remoteDisconnectAll, .filesEnded: "xmark.circle"
        case .confirm: "questionmark.circle"
        case .gatewaySignIn: "globe"
        case .hostedGiveUp: "xmark.circle"
        case .filesFetch, .filesUpload: "arrow.down.circle"
        case .photosSearchOn, .photosSearchOff, .photosIndexClear: IosAbility.photos.symbolName
        case .photosSave: "photo"
        case .camPhoto: IosAbility.camera.symbolName
        case .notifPost: IosAbility.agentNotifications.symbolName
        case .filesDownload: "arrow.up.circle"
        case .filesDownloadHeld: refused
        case .filesRequest: "questionmark.folder"
        case .permsRequest: "questionmark.circle"
        case .filesShareOn: "folder.badge.plus"
        case .filesShareOff: "folder.badge.minus"
        case .changesOn, .changesOff: changes
        case .contactsAdd, .contactsEdit, .contactsDelete, .calendarAdd, .calendarEdit, .calendarDelete,
             .remindersAdd, .remindersEdit, .remindersComplete, .remindersDelete,
             .healthWrite, .healthDelete:
            IosCommand.find(changeAction: action)?.ability?.symbolName ?? changes
        case .cmd: CommandText.findCommand(line: detail)?.ability?.symbolName ?? "terminal"
        }
    }

    private static func findAbility(named detail: String) -> IosAbility? {
        IosAbility.allCases.first { detail.hasSuffix(ActivityLine.scopeSeparator + $0.label) }
    }
}
