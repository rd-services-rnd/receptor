import Foundation
import ReceptorProtocol

public enum IosCommand: String, CaseIterable, Sendable, Equatable, Hashable {
    case status = "status"
    case skill = "skill"
    case perms = "perms"
    case permsRequest = "perms request"
    case doctor = "doctor"
    case auditList = "audit list"
    case auditVerify = "audit verify"
    case contactsSearch = "contacts search"
    case contactsGet = "contacts get"
    case contactsAdd = "contacts add"
    case contactsEdit = "contacts edit"
    case contactsDelete = "contacts delete"
    case calendarList = "calendar list"
    case calendarEvents = "calendar events"
    case calendarAdd = "calendar add"
    case calendarEdit = "calendar edit"
    case calendarDelete = "calendar delete"
    case remindersLists = "reminders lists"
    case remindersList = "reminders list"
    case remindersAdd = "reminders add"
    case remindersEdit = "reminders edit"
    case remindersComplete = "reminders complete"
    case remindersDelete = "reminders delete"
    case locFix = "loc fix"
    case locLast = "loc last"
    case photosAlbums = "photos albums"
    case photosSubjects = "photos subjects"
    case photosSearch = "photos search"
    case photosSheet = "photos sheet"
    case photosGet = "photos get"
    case photosSave = "photos save"
    case camPhoto = "cam photo"
    case notifPost = "notif post"
    case filesList = "files list"
    case filesRead = "files read"
    case filesHash = "files hash"
    case filesFetch = "files fetch"
    case filesShare = "files share"
    case filesReceive = "files receive"
    case filesLinks = "files links"
    case filesRevoke = "files revoke"
    case filesRequest = "files request"
    case sensorList = "sensor list"
    case sensorRead = "sensor read"
    case healthTypes = "health types"
    case healthRead = "health read"
    case healthDaily = "health daily"
    case healthSummary = "health summary"
    case healthChart = "health chart"
    case healthWrite = "health write"
    case healthDelete = "health delete"
    case shortcutsList = "shortcuts list"
    case shortcutsRun = "shortcuts run"
    case batch = "batch"

    public var name: String {
        rawValue
    }

    public var words: [String] {
        rawValue.split(separator: " ").map(String.init)
    }

    public static let linePrefix = "receptor"

    public static func find(line: String) -> IosCommand? {
        var lineWords = line.split(whereSeparator: \.isWhitespace).map(String.init)
        if lineWords.first == linePrefix {
            lineWords.removeFirst()
        }
        return allCases
            .sorted { $0.words.count > $1.words.count }
            .first { Array(lineWords.prefix($0.words.count)) == $0.words }
    }

    public var group: String {
        words[0]
    }

    public var tier: CommandTier {
        switch self {
        case .status, .skill, .perms, .permsRequest, .doctor, .auditList, .auditVerify, .sensorList, .healthTypes,
             .filesHash, .filesLinks, .filesRevoke, .filesRequest, .photosSubjects, .batch:
            .metadata
        case .contactsSearch, .contactsGet, .calendarList, .calendarEvents, .remindersLists, .remindersList,
             .locFix, .locLast, .photosAlbums, .photosSearch, .photosSheet, .photosGet, .filesList, .filesRead, .filesFetch,
             .filesShare, .filesReceive, .sensorRead, .healthRead, .healthDaily, .healthSummary, .healthChart, .shortcutsList:
            .read
        case .notifPost, .healthWrite, .healthDelete:
            .act
        case .contactsAdd, .contactsEdit, .contactsDelete, .calendarAdd, .calendarEdit, .calendarDelete,
             .remindersAdd, .remindersEdit, .remindersComplete, .remindersDelete, .photosSave, .camPhoto,
             .shortcutsRun:
            .outbound
        }
    }

    public var changeKind: ChangeKind? {
        switch self {
        case .contactsAdd, .calendarAdd, .remindersAdd, .healthWrite: .add
        case .contactsEdit, .calendarEdit, .remindersEdit, .remindersComplete: .edit
        case .contactsDelete, .calendarDelete, .remindersDelete, .healthDelete: .delete
        default: nil
        }
    }

    public var auditAction: OwnerAuditAction {
        switch self {
        case .photosSave: .photosSave
        case .camPhoto: .camPhoto
        case .notifPost: .notifPost
        case .contactsAdd: .contactsAdd
        case .contactsEdit: .contactsEdit
        case .contactsDelete: .contactsDelete
        case .calendarAdd: .calendarAdd
        case .calendarEdit: .calendarEdit
        case .calendarDelete: .calendarDelete
        case .remindersAdd: .remindersAdd
        case .remindersEdit: .remindersEdit
        case .remindersComplete: .remindersComplete
        case .remindersDelete: .remindersDelete
        case .healthWrite: .healthWrite
        case .healthDelete: .healthDelete
        default: .cmd
        }
    }

    public static func find(changeAction: OwnerAuditAction) -> IosCommand? {
        allCases.first { $0.changeKind != nil && $0.auditAction == changeAction }
    }

    public var ability: IosAbility? {
        switch self {
        case .status, .skill, .perms, .permsRequest, .doctor, .auditList, .auditVerify, .sensorList, .filesLinks, .filesRevoke, .photosSubjects, .batch:
            nil
        case .contactsSearch, .contactsGet, .contactsAdd, .contactsEdit, .contactsDelete:
            .contacts
        case .calendarList, .calendarEvents, .calendarAdd, .calendarEdit, .calendarDelete:
            .calendar
        case .remindersLists, .remindersList, .remindersAdd, .remindersEdit, .remindersComplete, .remindersDelete:
            .reminders
        case .camPhoto:
            .camera
        case .notifPost:
            .agentNotifications
        case .locFix, .locLast:
            .location
        case .photosAlbums, .photosSearch, .photosSheet, .photosGet, .photosSave:
            .photos
        case .filesList, .filesRead, .filesHash, .filesFetch, .filesShare, .filesReceive, .filesRequest:
            .files
        case .sensorRead:
            .motion
        case .healthTypes, .healthRead, .healthDaily, .healthSummary, .healthChart, .healthWrite, .healthDelete:
            .health
        case .shortcutsList, .shortcutsRun:
            .shortcuts
        }
    }

    public var asks: Bool {
        tier == .outbound || self == .filesShare || self == .batch
    }

    public var asksThroughNotice: Bool {
        self == .filesRequest
    }

    public var leavesDevice: Bool {
        self == .filesShare || self == .shortcutsRun
    }

    public var isListing: Bool {
        switch self {
        case .auditList, .contactsSearch, .calendarEvents, .remindersList, .photosSearch, .filesList, .filesLinks, .sensorList:
            true
        default:
            false
        }
    }

    public var isPauseExempt: Bool {
        self == .status
    }

    public static var groups: [String] {
        var seen: [String] = []
        for command in allCases where !seen.contains(command.group) {
            seen.append(command.group)
        }
        return seen
    }

    public static func find(argv: [String]) -> IosCommand? {
        allCases
            .filter { argv.starts(with: $0.words) }
            .max { $0.words.count < $1.words.count }
    }

    public static func listInGroup(_ group: String) -> [IosCommand] {
        allCases.filter { $0.group == group }
    }
}
