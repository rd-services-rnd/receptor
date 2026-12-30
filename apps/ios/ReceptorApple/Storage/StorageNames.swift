import Foundation

enum StorageNames {
    static let keychainService = "app.receptor.ios"
    static let appGroup = SigningTeam.current.appGroup
    static let folderName = "Receptor"
    static let logSubsystem = "app.receptor.ios"
    static let logCategory = "edge"
    static let backgroundGraceName = "receptor-address"
    static let fileProtection = FileProtectionType.completeUntilFirstUserAuthentication
    static let dataWriteProtection = Data.WritingOptions.completeFileProtectionUntilFirstUserAuthentication
    static var keychainAccessibility: CFString { kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly }
}

enum StorageFileName: String, Sendable {
    case installed = "installed.txt"
    case connectionHistory = "connection-history.json"
    case audit = "audit.jsonl"
    case oauth = "oauth.json"
    case oauthUnreadable = "oauth.unreadable.json"
    case hostedGiveUp = "hosted-give-up.txt"
    case sharing = "ai-sharing.txt"
    case owner = "owner.json"
    case ownerUnreadable = "owner.unreadable.json"
    case photoSearchSettings = "photo-search-settings.json"
    case photoSearchSettingsUnreadable = "photo-search-settings.unreadable.json"
    case shortcuts = "shortcuts.json"
    case status = "status.json"
    case remoteSeq = "remote-seq.txt"
    case sharedFiles = "shared-files.json"
    case sharedFilesUnreadable = "shared-files.unreadable.json"
    case fileLinks = "file-links.json"
    case fileLinksUnreadable = "file-links.unreadable.json"
    case activityReferences = "activity-references.json"
    case activityReferencesUnreadable = "activity-references.unreadable.json"
    case healthOwners = "health-owners.json"
    case problems = "problems.json"
    case problemsUnreadable = "problems.unreadable.json"
    case accessAsks = "access-asks.json"
    case accessAsksUnreadable = "access-asks.unreadable.json"
    case setupProgress = "setup-progress.json"
    case setupProgressUnreadable = "setup-progress.unreadable.json"
    case permissionRequests = "permission-requests.json"
    case permissionRequestsUnreadable = "permission-requests.unreadable.json"
    case usePopUps = "use-pop-ups.json"
    case usePopUpsUnreadable = "use-pop-ups.unreadable.json"
    case relayStub = "relay-stub.json"
}
