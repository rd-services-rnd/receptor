public enum ActivityItem: Codable, Sendable, Equatable {
    case file(path: String, version: FileVersion?)
    case photo(id: String, copyPath: String?)
    case contact(id: String)
    case event(id: String, startMs: Int64?)
    case reminder(id: String)

    public static func build(_ link: FileLink) -> ActivityItem {
        switch FilesShareSource.find(link.path) {
        case .photo(let id): .photo(id: id, copyPath: nil)
        case .file(let path): .file(path: path, version: link.version)
        }
    }

    public static func build(_ event: CalendarEvent) -> ActivityItem {
        .event(id: event.id, startMs: event.isRepeating ? event.occurrenceMs : nil)
    }

    public var isServedFromItsPlace: Bool {
        switch self {
        case .file: true
        case .photo, .contact, .event, .reminder: false
        }
    }

    public var sectionTitle: String {
        switch self {
        case .file: "File"
        case .photo: "Photo"
        case .contact: "Contact"
        case .event: "Event"
        case .reminder: "Reminder"
        }
    }
}

public struct ActivitySubject: Sendable, Equatable {
    public let item: ActivityItem?
    public let link: ActivityLink?

    public init(item: ActivityItem? = nil, link: ActivityLink? = nil) {
        self.item = item
        self.link = link
    }

    public static func build(_ link: FileLink, device: DeviceSet.Handle? = nil) -> ActivitySubject {
        ActivitySubject(item: .build(link), link: .build(link, device: device))
    }
}
