public enum SetupChoice: Codable, Equatable, Hashable, Sendable {
    case signInFirst
    case pickedQuestion
    case helpMeChoose
    case app(ConnectApp)
    case computer
    case alreadyAdded
    case firstTime
    case replacePhone

    var app: ConnectApp? {
        guard case .app(let app) = self else { return nil }
        return app
    }

    var answersTheQuestion: Bool {
        self == .pickedQuestion || self == .helpMeChoose
    }

    var changesOnlyTheSteps: Bool {
        switch self {
        case .computer, .alreadyAdded, .firstTime, .replacePhone: true
        case .signInFirst, .pickedQuestion, .helpMeChoose, .app: false
        }
    }
}
