import ReceptorCore
import ReceptorProtocol

enum ModeOption: CaseIterable, Identifiable {
    case readOnly
    case careful
    case askMeFirst

    var id: Self { self }

    static let atSignIn: ModeOption = .readOnly

    var mode: AgentMode {
        switch self {
        case .readOnly: .readOnly
        case .careful: .careful
        case .askMeFirst: .askMeFirst
        }
    }

    var label: String {
        mode.label
    }

    var line: String {
        switch self {
        case .readOnly: "Can read shared data. Can’t make changes."
        case .careful: "Can read shared data. Asks before each change."
        case .askMeFirst: "Asks before each read or change."
        }
    }

    var symbolName: String {
        switch self {
        case .readOnly: "eye"
        case .careful: "checkmark.shield"
        case .askMeFirst: "questionmark.circle"
        }
    }

    static func find(_ view: ModeView) -> ModeOption? {
        guard case .named(let mode) = view else {
            return nil
        }
        return allCases.first { $0.mode == mode }
    }
}
