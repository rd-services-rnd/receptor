import ReceptorCore

enum AbilityGroup: CaseIterable, Identifiable {
    case personal
    case health
    case media
    case other

    var id: Self { self }

    var title: String {
        switch self {
        case .personal: "Personal data"
        case .health: "Health and fitness"
        case .media: "Photos and files"
        case .other: "Other abilities"
        }
    }

    var abilities: [IosAbility] {
        switch self {
        case .personal: [.contacts, .calendar, .reminders]
        case .health: [.health]
        case .media: [.photos, .files]
        case .other: [.agentNotifications, .camera, .location, .motion, .shortcuts]
        }
    }

    static func listOffered(isOnDevice: (IosAbility) -> Bool) -> [AbilityGroup] {
        allCases.filter { $0.abilities.contains(where: isOnDevice) }
    }

    static let ordered: [IosAbility] = allCases.flatMap(\.abilities)

    static func sort(_ abilities: Set<IosAbility>) -> [IosAbility] {
        ordered.filter(abilities.contains)
    }

    static func listMissing(from abilities: Set<IosAbility>) -> [IosAbility] {
        ordered.filter { !abilities.contains($0) }
    }
}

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

    var ownedName: String {
        switch self {
        case .health: label
        case .motion: "your motion and fitness data"
        case .contacts, .calendar, .reminders, .location, .photos, .files, .agentNotifications, .camera, .shortcuts:
            "your \(label.lowercased())"
        }
    }

    var examplePrompt: String {
        switch self {
        case .contacts: "What’s my dentist’s phone number?"
        case .calendar: "What’s on my calendar tomorrow?"
        case .reminders: "What’s on my shopping list?"
        case .location: "Where am I right now?"
        case .photos: "Find my photos from last weekend."
        case .files: "Summarise the files I shared."
        case .agentNotifications: "Send me a notification when you’re done."
        case .camera: "Take a photo of my desk."
        case .motion: "How many steps have I taken today?"
        case .health: "How did I sleep this week?"
        case .shortcuts: "Which shortcuts can you run?"
        }
    }

    var agentsFooter: String? {
        switch self {
        case .camera: CameraText.agentsFooter
        case .agentNotifications: AgentNotice.agentsFooter
        default: nil
        }
    }
}
