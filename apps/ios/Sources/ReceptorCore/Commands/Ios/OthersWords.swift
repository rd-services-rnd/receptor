public enum OthersWords: Sendable, Equatable {
    case none
    case inItems(of: String)
    case inFile

    static let activityLabel = "Activity"

    func buildTaint(nowMs: Int64) -> Taint? {
        switch self {
        case .none: nil
        case .inItems(let what): .read(what: what, atMs: nowMs)
        case .inFile: .viewedFile
        }
    }
}

extension IosCommand {
    public var othersWords: OthersWords {
        switch self {
        case .status, .skill, .perms, .permsRequest, .doctor, .auditVerify, .sensorList, .sensorRead, .locFix, .locLast,
             .contactsDelete, .calendarDelete, .remindersDelete, .photosSubjects, .photosSave, .camPhoto, .notifPost,
             .filesHash, .filesShare, .filesReceive, .filesLinks, .filesRevoke,
             .healthTypes, .healthDaily, .healthSummary, .healthChart, .healthWrite, .healthDelete,
             .shortcutsList, .shortcutsRun, .batch:
            .none
        case .auditList:
            .inItems(of: OthersWords.activityLabel)
        case .contactsSearch, .contactsGet, .contactsAdd, .contactsEdit:
            .inItems(of: IosAbility.contacts.label)
        case .calendarList, .calendarEvents, .calendarAdd, .calendarEdit:
            .inItems(of: IosAbility.calendar.label)
        case .remindersLists, .remindersList, .remindersAdd, .remindersEdit, .remindersComplete:
            .inItems(of: IosAbility.reminders.label)
        case .photosAlbums, .photosSearch, .photosSheet, .photosGet:
            .inItems(of: IosAbility.photos.label)
        case .filesList, .filesRequest:
            .inItems(of: IosAbility.files.label)
        case .healthRead:
            .inItems(of: IosAbility.health.label)
        case .filesRead, .filesFetch:
            .inFile
        }
    }
}
