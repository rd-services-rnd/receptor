import Foundation
import ReceptorProtocol

private let everyKind = Set(Outbound.allCases)

extension AgentMode {
    public static let shownFirst: [AgentMode] = [.readOnly, .careful]
    public static let more: [AgentMode] = [.askMeFirst, .trusted, .autopilot, .fullAccess]
    public static let atSignIn: AgentMode = .readOnly
    public static let brake: AgentMode = .careful

    public var label: String {
        switch self {
        case .askMeFirst: "Ask me first"
        case .readOnly: "Read only"
        case .careful: "Careful"
        case .trusted: "Trusted"
        case .autopilot: "Autopilot"
        case .fullAccess: "Full access"
        }
    }

    public var subtitle: String {
        switch self {
        case .askMeFirst: "Asks you before every step"
        case .readOnly: "Can read shared data, can't make changes"
        case .careful: "Uses allowed apps and asks before sending"
        case .trusted: "Uses any app you haven't hidden and runs code offline"
        case .autopilot: "Acts without asking and runs code on allowed sites"
        case .fullAccess: "Acts without asking, uses the risky abilities you've turned on and runs code on any site"
        }
    }

    public var settings: AgentSettings {
        switch self {
        case .askMeFirst:
            AgentSettings(
                uncheckedAsksEveryStep: true,
                canAct: true,
                canUseAnyApp: false,
                asking: everyKind,
                asksAfterReading: true,
                messagingApps: .always,
                code: .none,
                internet: .off,
                usesRiskyAbilities: false
            )
        case .readOnly:
            AgentSettings(
                uncheckedAsksEveryStep: false,
                canAct: false,
                canUseAnyApp: false,
                asking: everyKind,
                asksAfterReading: true,
                messagingApps: .always,
                code: .none,
                internet: .off,
                usesRiskyAbilities: false
            )
        case .careful:
            AgentSettings(
                uncheckedAsksEveryStep: false,
                canAct: true,
                canUseAnyApp: false,
                asking: everyKind,
                asksAfterReading: true,
                messagingApps: .always,
                code: .none,
                internet: .off,
                usesRiskyAbilities: false
            )
        case .trusted:
            AgentSettings(
                uncheckedAsksEveryStep: false,
                canAct: true,
                canUseAnyApp: true,
                asking: [],
                asksAfterReading: true,
                messagingApps: .afterReading,
                code: .offline,
                internet: .off,
                usesRiskyAbilities: false
            )
        case .autopilot:
            AgentSettings(
                uncheckedAsksEveryStep: false,
                canAct: true,
                canUseAnyApp: true,
                asking: [],
                asksAfterReading: false,
                messagingApps: .never,
                code: .offline,
                internet: .allowedSites,
                usesRiskyAbilities: false
            )
        case .fullAccess:
            AgentSettings(
                uncheckedAsksEveryStep: false,
                canAct: true,
                canUseAnyApp: true,
                asking: [],
                asksAfterReading: false,
                messagingApps: .never,
                code: .online,
                internet: .anySite,
                usesRiskyAbilities: true
            )
        }
    }

    public static func findMatch(_ settings: AgentSettings) -> AgentMode? {
        allCases.first { $0.settings == settings }
    }
}

extension MessagingAsking {
    public func toAfterReadingSwitch(_ isOn: Bool) -> MessagingAsking {
        switch self {
        case .always: .always
        case .afterReading, .never: isOn ? .afterReading : .never
        }
    }
}
