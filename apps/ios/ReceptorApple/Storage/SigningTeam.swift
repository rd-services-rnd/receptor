import Foundation

enum SigningTeam: Equatable {
    case paid
    case personal

    static var current: SigningTeam {
        #if RECEPTOR_PERSONAL_TEAM
        .personal
        #else
        .paid
        #endif
    }

    var appGroup: String {
        switch self {
        case .paid: "group.app.receptor.ios"
        case .personal: "group.app.receptor.ios.dev"
        }
    }

    var canReceivePush: Bool {
        self == .paid
    }
}
