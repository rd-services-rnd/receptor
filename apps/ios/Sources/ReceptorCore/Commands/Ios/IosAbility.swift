import Foundation

public enum IosAbility: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case contacts = "contacts"
    case calendar = "calendar"
    case reminders = "reminders"
    case location = "location"
    case photos = "photos"
    case files = "files"
    case agentNotifications = "agent_notifications"
    case camera = "camera"
    case motion = "motion"
    case health = "health"
    case shortcuts = "shortcuts"

    public var key: String {
        rawValue
    }

    public var label: String {
        switch self {
        case .contacts: "Contacts"
        case .calendar: "Calendar"
        case .reminders: "Reminders"
        case .location: "Location"
        case .photos: "Photos"
        case .files: "Files"
        case .agentNotifications: "Agent notifications"
        case .camera: "Camera"
        case .motion: "Motion and fitness"
        case .health: "Apple Health"
        case .shortcuts: "Shortcuts"
        }
    }

    public static func find(_ key: String) -> IosAbility? {
        IosAbility(rawValue: key)
    }
}
