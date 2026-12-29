import ReceptorCore
import ReceptorProtocol

enum ModeOption: CaseIterable, Identifiable {
    case readOnly
    case careful
    case askMeFirst

    var id: Self { self }

    static let shownFirst: [ModeOption] = [.readOnly, .careful]
    static let more: [ModeOption] = [.askMeFirst]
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

    func buildLine(canAskToChange: Bool) -> String {
        switch self {
        case .readOnly: "Can read shared data. Can’t make changes."
        case .careful: canAskToChange ? "Asks before each change." : "Can read shared data. Changes are off."
        case .askMeFirst: canAskToChange ? "Asks before each read or change." : "Asks before each read. Changes are off."
        }
    }

    func buildOffer(canAskToChange: Bool) -> String {
        guard !canAskToChange else {
            return buildLine(canAskToChange: true)
        }
        return switch self {
        case .readOnly: buildLine(canAskToChange: false)
        case .careful: "Asks before each change, once you allow changes."
        case .askMeFirst: "Asks before each read, and each change once you allow changes."
        }
    }

    var summary: String {
        self == .readOnly ? "\(label) · Can’t make changes" : label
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
