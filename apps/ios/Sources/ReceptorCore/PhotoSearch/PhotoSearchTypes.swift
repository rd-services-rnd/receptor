import Foundation
import ReceptorProtocol

public enum PhotoSearchSwitch: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case subject = "subject"
    case text = "text"

    public var key: String { rawValue }
    public var auditName: String { "photo \(key) search" }
    public var biometricReason: String {
        self == .subject ? PhotoSearchCopy.subjectBiometricReason : PhotoSearchCopy.textBiometricReason
    }
    public var ownerLabel: String {
        self == .subject ? PhotoSearchCopy.subjectSwitchTitle : PhotoSearchCopy.textSwitchTitle
    }
}

public struct PhotoSearchSettings: Codable, Sendable, Equatable, Hashable {
    public static let statusKey = "photo_search"
    public let isSubjectOn: Bool
    public let isTextOn: Bool

    public init(isSubjectOn: Bool = false, isTextOn: Bool = false) {
        self.isSubjectOn = isSubjectOn
        self.isTextOn = isTextOn
    }

    public var isAnyOn: Bool { isSubjectOn || isTextOn }

    public func isOn(_ switchKind: PhotoSearchSwitch) -> Bool {
        switchKind == .subject ? isSubjectOn : isTextOn
    }

    public func with(_ switchKind: PhotoSearchSwitch, isOn: Bool) -> Self {
        Self(isSubjectOn: switchKind == .subject ? isOn : isSubjectOn, isTextOn: switchKind == .text ? isOn : isTextOn)
    }

    public func allows(_ requested: Self) -> Bool {
        (!requested.isSubjectOn || isSubjectOn) && (!requested.isTextOn || isTextOn)
    }

    public func toStatusLine() -> String {
        PhotoSearchSwitch.allCases.map { "photo \($0.key) search: \(isOn($0) ? "on" : "off")" }.joined(separator: ", ")
    }

    public func dateOnlyNote(hasAlbum: Bool = false) -> String? {
        guard let (problem, action) = findDisabled(true, true) else { return nil }
        let filter = hasAlbum ? "date and album only" : "date only"
        return "Note: \(problem) off on this phone, so these are filtered by \(filter). "
            + PhotoSearchCopy.lookThroughSheets + " "
            + "To search all of them, the owner can turn \(action) on in Receptor."
    }

    public func findRefusal(needsSubject: Bool, needsText: Bool, ownerName: String) -> CommandFailure? {
        guard let (problem, action) = findDisabled(needsSubject, needsText) else { return nil }
        return Reasons.fail(.abilityOff, "Photo \(problem) off on this phone.", hint: "\(PhotoSearchCopy.lookThroughSheets) To search all of them, \(ownerName) can turn photo \(action) on in Receptor.")
    }

    private func findDisabled(_ subject: Bool, _ text: Bool) -> (String, String)? {
        switch (subject && !isSubjectOn, text && !isTextOn) {
        case (true, true): ("subject and text search are", "search")
        case (true, false): ("subject search is", "subject search")
        case (false, true): ("text search is", "text search")
        case (false, false): nil
        }
    }
}

public struct PhotoPendingDeletion: Codable, Sendable, Equatable, Hashable {
    public let clearAll: Bool
    public let switches: Set<PhotoSearchSwitch>
    public static let none = Self(clearAll: false, switches: [])
    public var isEmpty: Bool { !clearAll && switches.isEmpty }

    public func adding(_ switchKind: PhotoSearchSwitch) -> Self {
        clearAll ? self : Self(clearAll: false, switches: switches.union([switchKind]))
    }

    public func addingClearAll() -> Self {
        Self(clearAll: true, switches: [])
    }
}

public struct PhotoSearchSettingsFile: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = Self(settings: PhotoSearchSettings(), pendingDeletion: .none)
    public let settings: PhotoSearchSettings
    public let pendingDeletion: PhotoPendingDeletion

    public init(settings: PhotoSearchSettings, pendingDeletion: PhotoPendingDeletion = .none) {
        self.settings = settings
        self.pendingDeletion = pendingDeletion
    }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        settings = try values.decode(PhotoSearchSettings.self, forKey: .settings)
        pendingDeletion = try values.decodeIfPresent(PhotoPendingDeletion.self, forKey: .pendingDeletion) ?? .none
    }
}

public enum PhotoSearchAssetKind: String, Codable, Sendable, Equatable, Hashable {
    case photo, live, video, other
}

public struct PhotoLibraryAsset: Sendable, Equatable, Hashable {
    public let id: String
    public let takenAtMs: Int64?
    public let modifiedMs: Int64?
    public let width: Int
    public let height: Int
    public let kind: PhotoSearchAssetKind
    public let isFavourite: Bool

    public init(
        id: String,
        takenAtMs: Int64? = nil,
        modifiedMs: Int64? = nil,
        width: Int = 0,
        height: Int = 0,
        kind: PhotoSearchAssetKind = .photo,
        isFavourite: Bool = false
    ) {
        self.id = id
        self.takenAtMs = takenAtMs
        self.modifiedMs = modifiedMs
        self.width = width
        self.height = height
        self.kind = kind
        self.isFavourite = isFavourite
    }

    public var isImage: Bool { kind == .photo || kind == .live }
}

public struct PhotoLabel: Codable, Sendable, Equatable, Hashable {
    public let text: String
    public let confidence: Float

    public init(
        text: String,
        confidence: Float
    ) {
        self.text = text
        self.confidence = confidence
    }
}

public struct IndexedPhoto: Codable, Sendable, Equatable, Hashable {
    public let id: String
    public let modifiedMs: Int64?
    public let takenAtMs: Int64?
    public let labels: [PhotoLabel]?
    public let labellerRevision: String
    public let recognizedText: String?
    public let textRevision: String
    public let isLabelsUnreadable: Bool
    public let isTextUnreadable: Bool
    public var isUnreadable: Bool { isLabelsUnreadable || isTextUnreadable }

    public init(
        id: String,
        modifiedMs: Int64? = nil,
        takenAtMs: Int64? = nil,
        labels: [PhotoLabel]? = nil,
        labellerRevision: String = "",
        recognizedText: String? = nil,
        textRevision: String = "",
        isUnreadable: Bool = false,
        isLabelsUnreadable: Bool? = nil,
        isTextUnreadable: Bool? = nil
    ) {
        self.id = id
        self.modifiedMs = modifiedMs
        self.takenAtMs = takenAtMs
        self.labels = labels
        self.labellerRevision = labellerRevision
        self.recognizedText = recognizedText
        self.textRevision = textRevision
        self.isLabelsUnreadable = isLabelsUnreadable ?? isUnreadable
        self.isTextUnreadable = isTextUnreadable ?? isUnreadable
    }
}

public struct PhotoSearchCoverage: Sendable, Equatable, Hashable {
    public let searchedCount: Int
    public let totalCount: Int
    public let unreadablePhotoCount: Int
    public let inCloudCount: Int

    public init(
        searchedCount: Int,
        totalCount: Int,
        unreadablePhotoCount: Int = 0,
        inCloudCount: Int = 0
    ) {
        self.searchedCount = searchedCount
        self.totalCount = totalCount
        self.unreadablePhotoCount = unreadablePhotoCount
        self.inCloudCount = inCloudCount
    }

    public var isComplete: Bool { searchedCount + unreadablePhotoCount >= totalCount }

    public func formatNotes() -> [String] {
        var notes: [String] = []
        if !isComplete {
            notes.append("Note: \(Self.formatCount(searchedCount)) of \(Self.formatCount(totalCount)) photos searched so far. \(PhotoSearchCopy.lookThroughSheets)")
        }
        if unreadablePhotoCount == 1 {
            notes.append("Note: 1 photo couldn't be read.")
        } else if unreadablePhotoCount > 1 {
            notes.append("Note: \(Self.formatCount(unreadablePhotoCount)) photos couldn't be read.")
        }
        if inCloudCount == 1 {
            notes.append("Note: 1 photo is in iCloud and wasn't searched yet.")
        } else if inCloudCount > 1 {
            notes.append("Note: \(Self.formatCount(inCloudCount)) photos are in iCloud and weren't searched yet.")
        }
        return notes
    }

    public static func formatCount(_ value: Int) -> String {
        var digits = String(value.magnitude)
        var suffix = ""
        while digits.count > 3 {
            suffix = "," + String(digits.suffix(3)) + suffix
            digits.removeLast(3)
        }
        return (value < 0 ? "-" : "") + digits + suffix
    }
}

public struct PhotoSearchHit: Sendable, Equatable {
    public let photo: PhotoLibraryAsset
    public let matchedLabels: [String]
    public let snippet: String?

    public init(
        photo: PhotoLibraryAsset,
        matchedLabels: [String] = [],
        snippet: String? = nil
    ) {
        self.photo = photo
        self.matchedLabels = matchedLabels
        self.snippet = snippet
    }
}

public struct PhotoSearchRequest: Sendable, Equatable {
    public let albumId: String?
    public let subject: String?
    public let text: String?
    public let sinceMs: Int64?
    public let untilMs: Int64?
    public let limit: Int

    public init(
        albumId: String? = nil,
        subject: String? = nil,
        text: String? = nil,
        sinceMs: Int64? = nil,
        untilMs: Int64? = nil,
        limit: Int
    ) {
        self.albumId = albumId
        self.subject = subject
        self.text = text
        self.sinceMs = sinceMs
        self.untilMs = untilMs
        self.limit = limit
    }
}

public struct PhotoSearchResult: Sendable, Equatable {
    public let hits: [PhotoSearchHit]
    public let coverage: PhotoSearchCoverage

    public init(
        hits: [PhotoSearchHit],
        coverage: PhotoSearchCoverage
    ) {
        self.hits = hits
        self.coverage = coverage
    }
}

public struct PhotoLibraryChanges: Sendable, Equatable {
    public let insertedIds: Set<String>
    public let updatedIds: Set<String>
    public let deletedIds: Set<String>

    public init(
        insertedIds: Set<String> = [],
        updatedIds: Set<String> = [],
        deletedIds: Set<String> = []
    ) {
        self.insertedIds = insertedIds
        self.updatedIds = updatedIds
        self.deletedIds = deletedIds
    }
}
