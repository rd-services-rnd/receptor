enum AppTab: Hashable, CaseIterable {
    case home
    case abilities
    case activity

    var title: String {
        switch self {
        case .home: "Home"
        case .abilities: "Abilities"
        case .activity: "Activity"
        }
    }

    var symbolName: String {
        switch self {
        case .home: "house"
        case .abilities: "slider.horizontal.3"
        case .activity: "clock"
        }
    }

    var brandTitle: String {
        self == .home ? AppTab.appName : title
    }

    static let appName = "Receptor"
}
