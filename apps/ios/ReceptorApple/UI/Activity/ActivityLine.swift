import ReceptorCore
import ReceptorProtocol

struct ActivityLine: Equatable {
    let title: String
    let who: String
    let detail: String
    let outcomeNote: String?
    let isWorthALook: Bool
    let symbolName: String

    static let deviceScope = "This phone"
    static let scopeSeparator = ": "
    static let youName = "You"
    static let receptorName = "Receptor"
    static let goneAgentName = "A disconnected agent"
    static let answerSeparator = ": "
    static let dashboardSuffix = " (from your dashboard)"
    static let connectionIdOpener = " ("

    @MainActor
    static func build(_ entry: AuditEntry, agentName: String?, deviceNoun: String = DeviceWord.noun) -> ActivityLine {
        let isOk = entry.outcome == AuditLog.okOutcome
        return ActivityLine(
            title: RequestText.toVisibleLine(buildTitle(entry, isOk: isOk, deviceNoun: deviceNoun)),
            who: RequestText.toVisibleLine(buildWho(entry, agentName: agentName)),
            detail: RequestText.toVisible(entry.detail),
            outcomeNote: isOk ? nil : ActivityOutcome.toNote(entry.outcome),
            isWorthALook: !isOk,
            symbolName: isOk ? ActivitySymbol.build(entry) : ActivitySymbol.refused
        )
    }

    func buildSubtitle(isWhoShown: Bool) -> String? {
        let parts = [isWhoShown ? who : nil, outcomeNote].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    static func isOwnerActor(_ actor: String) -> Bool {
        actor == OwnerAuditAction.ownerActor
    }

    private static func isServerRemoval(_ entry: AuditEntry) -> Bool {
        entry.action == OwnerAuditAction.hostedGiveUp.key && entry.actor == OwnerAuditAction.systemActor
    }

    private static func buildWho(_ entry: AuditEntry, agentName: String?) -> String {
        if entry.actor == OwnerAuditAction.systemActor {
            return receptorName
        }
        guard isOwnerActor(entry.actor) else {
            return agentName ?? goneAgentName
        }
        return OAuthAuditAction(rawValue: entry.action) == nil ? youName : receptorName
    }

    private static func buildTitle(_ entry: AuditEntry, isOk: Bool, deviceNoun: String) -> String {
        if let action = OwnerAuditAction(rawValue: entry.action) {
            return buildOwnerTitle(action, entry: entry, isOk: isOk, deviceNoun: deviceNoun)
        }
        if let action = OAuthAuditAction(rawValue: entry.action) {
            return buildSignInTitle(action, outcome: entry.outcome, isOk: isOk)
        }
        if entry.action == McpToolName.view.rawValue {
            return isOk ? "Viewed \(entry.detail)" : "Couldn’t view \(entry.detail)"
        }
        return "Recorded an event"
    }

    private static func buildOwnerTitle(_ action: OwnerAuditAction, entry: AuditEntry, isOk: Bool, deviceNoun: String) -> String {
        let detail = entry.detail
        let outcome = entry.outcome
        let scoped = splitScope(detail)
        switch action {
        case .accessPause: return "Paused everything"
        case .accessResume: return "Turned access back on"
        case .agentPause: return "Paused \(detail)"
        case .agentResume: return "Resumed \(detail)"
        case .modeSet: return "Changed \(scoped.scope) to \(scoped.value)"
        case .abilityOn:
            return scoped.scope == deviceScope ? "Turned on \(scoped.value)" : "Shared \(scoped.value) with \(scoped.scope)"
        case .abilityOff:
            return scoped.scope == deviceScope
                ? "Turned off \(scoped.value)"
                : "Stopped sharing \(scoped.value) with \(scoped.scope)"
        case .connectionRename: return "Renamed \(detail)"
        case .revoke: return "Disconnected \(detail)"
        case .confirm: return buildAnswerTitle(detail, outcome: CommandAskAnswer.find(auditOutcome: outcome))
        case .cmd: return buildCommandTitle(detail, isOk: isOk)
        case .signInEnded: return "Signed out of \(detail)"
        case .remotePause: return "Paused everything\(dashboardSuffix)"
        case .remotePauseAgent:
            return outcome == RemoteNarrowing.noSuchConnectionOutcome
                ? "Your dashboard tried to pause an unknown connection"
                : "Paused \(detail)\(dashboardSuffix)"
        case .remoteRevoke:
            return outcome == RemoteNarrowing.noSuchConnectionOutcome
                ? "Your dashboard tried to disconnect an unknown connection"
                : "Disconnected \(detail.components(separatedBy: connectionIdOpener).first ?? detail)\(dashboardSuffix)"
        case .remoteDisconnectAll: return "Disconnected everything\(dashboardSuffix)"
        case .gatewaySignIn:
            return outcome == GatewaySignIn.declinedOutcome ? "Didn’t link Receptor to \(detail)" : "Linked Receptor to \(detail)"
        case .hostedGiveUp:
            return isServerRemoval(entry)
                ? "Receptor’s servers removed this \(deviceNoun)"
                : "Removed this \(deviceNoun) from Receptor"
        case .filesFetch: return isOk ? "Received a file from \(detail)" : "Couldn’t receive a file from \(detail)"
        case .changesOn: return "Let \(detail) ask to make changes"
        case .changesOff: return "Stopped \(detail) asking to make changes"
        case .contactsAdd, .contactsEdit, .contactsDelete, .calendarAdd, .calendarEdit, .calendarDelete,
             .remindersAdd, .remindersEdit, .remindersComplete, .remindersDelete,
             .healthWrite, .healthDelete:
            return buildChangeTitle(action, item: detail, isOk: isOk)
        case .photosSearchOn: return "Turned on \(detail)"
        case .photosSearchOff: return "Turned off \(detail)"
        case .photosIndexClear: return PhotoSearchCopy.activityClearedLine
        case .photosSave: return isOk ? CommandText.build(.photosSave).done : "Couldn’t save to Photos"
        case .camPhoto: return buildActTitle(.camPhoto, isOk: isOk)
        case .notifPost: return buildActTitle(.notifPost, isOk: isOk)
        case .filesDownload: return isOk ? "Sent \(detail)" : "Didn’t finish sending \(detail)"
        case .filesUpload: return "Received \(detail)"
        case .filesEnded: return isOwnerActor(entry.actor) ? "Ended a file link for \(detail)" : "Ended file links for \(detail)"
        case .filesDownloadHeld: return "Download refused while \(detail) was paused"
        case .filesRequest: return isOk ? CommandText.build(.filesRequest).done : "Didn’t share a folder or file with \(detail)"
        case .permsRequest: return isOk ? CommandText.build(.permsRequest).done : "Didn’t turn on what \(detail) asked for"
        case .filesShareOn:
            return scoped.scope == deviceScope ? "Added \(scoped.value)" : "Shared \(scoped.value) with \(scoped.scope)"
        case .filesShareOff:
            return scoped.scope == deviceScope
                ? "Removed \(scoped.value)"
                : "Stopped sharing \(scoped.value) with \(scoped.scope)"
        }
    }

    private static func buildActTitle(_ command: IosCommand, isOk: Bool) -> String {
        let text = CommandText.build(command)
        return isOk ? text.done : "Couldn’t \(text.attempt)"
    }

    private static func buildAnswerTitle(_ detail: String, outcome: CommandAskAnswer?) -> String {
        let parts = detail.range(of: answerSeparator).map { (String(detail[..<$0.lowerBound]), String(detail[$0.upperBound...])) }
        if parts == nil, !detail.isEmpty { return detail }
        let agent = parts?.0 ?? goneAgentName
        let attempt = parts.flatMap { CommandText.findCommand(line: $0.1) }.map { CommandText.build($0).attempt } ?? "run a command"
        switch outcome {
        case .approved: return "Allowed \(agent) to \(attempt)"
        case .declined: return "Didn’t allow \(agent) to \(attempt)"
        case .noAnswer: return "Missed \(agent)’s request to \(attempt)"
        case .busy, nil: return "Answered \(agent)’s request to \(attempt)"
        }
    }

    private static func buildChangeTitle(_ action: OwnerAuditAction, item: String, isOk: Bool) -> String {
        guard let command = IosCommand.find(changeAction: action) else {
            return isOk ? "Made a change" : "A change wasn’t made"
        }
        let text = CommandText.build(command)
        let title = isOk ? text.done : "Couldn’t \(text.attempt)"
        return item.isEmpty ? title : "\(title)\(answerSeparator)\(item)"
    }

    private static func buildCommandTitle(_ line: String, isOk: Bool) -> String {
        guard let command = CommandText.findCommand(line: line) else {
            return isOk ? "Ran a command" : "A command didn’t run"
        }
        let text = CommandText.build(command)
        return isOk ? text.done : "Couldn’t \(text.attempt)"
    }

    private static func buildSignInTitle(_ action: OAuthAuditAction, outcome: String, isOk: Bool) -> String {
        switch action {
        case .signInToken: isOk ? "Agent signed in" : "A sign-in didn’t finish"
        case .signInHandedBack: isOk ? "Approved a sign-in" : "Declined a sign-in"
        case .signInReplaced: "Replaced an older connection"
        case .tokenRefused: "Refused an unknown sign-in"
        }
    }

    private static func splitScope(_ detail: String) -> (scope: String, value: String) {
        guard let range = detail.range(of: scopeSeparator, options: .backwards) else {
            return (detail, detail)
        }
        return (String(detail[..<range.lowerBound]), String(detail[range.upperBound...]))
    }
}
