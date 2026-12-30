import ReceptorCore

extension IosAbility {
    var symbolName: String {
        switch self {
        case .contacts: "person.crop.circle"
        case .calendar: "calendar"
        case .reminders: "checklist"
        case .location: "location"
        case .photos: "photo.on.rectangle"
        case .files: "folder"
        case .agentNotifications: "bell"
        case .camera: "camera"
        case .motion: "figure.walk"
        case .health: "heart.text.square"
        case .shortcuts: "square.2.layers.3d"
        }
    }
}
