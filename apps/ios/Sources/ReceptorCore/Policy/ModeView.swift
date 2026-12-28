import Foundation
import ReceptorProtocol

public enum ModeView: Sendable, Equatable, Hashable {
    case named(AgentMode)
    case custom(sameAs: AgentMode?)

    public var key: String {
        switch self {
        case .named(let mode): mode.key
        case .custom: AgentModeChoice.customKey
        }
    }

    public var label: String {
        switch self {
        case .named(let mode): mode.label
        case .custom(let sameAs?): "Custom, same as \(sameAs.label)"
        case .custom(nil): "Custom"
        }
    }

    public static func resolve(choice: AgentModeChoice, settings: AgentSettings) -> ModeView {
        let match = AgentMode.findMatch(settings)
        if let match, choice == .named(match) {
            return .named(match)
        }
        return .custom(sameAs: match)
    }
}
