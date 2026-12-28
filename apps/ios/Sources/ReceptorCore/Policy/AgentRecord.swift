import Foundation
import ReceptorProtocol

public struct AgentRecord: Codable, Sendable, Equatable, Hashable {
    public let choice: AgentModeChoice
    public let settings: AgentSettings

    public init(choice: AgentModeChoice, settings: AgentSettings) {
        self.choice = choice
        self.settings = settings
    }

    public var view: ModeView {
        ModeView.resolve(choice: choice, settings: settings)
    }

    public static func build(_ mode: AgentMode) -> AgentRecord {
        AgentRecord(choice: .named(mode), settings: mode.settings)
    }
}
