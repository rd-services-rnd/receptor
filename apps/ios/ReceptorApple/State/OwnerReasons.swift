import Foundation
import ReceptorCore
import ReceptorProtocol

enum OwnerReasons {
    static let shareAbilities = "Share these abilities with agents you connect."
    static let pause = "Pause access."
    static let resume = "Turn access back on for your agents."
    static let approveRequest = "Approve this request."
    static let showLink = "Show this link."

    @MainActor
    static func share(_ ability: IosAbility) -> String {
        "Share \(ability.label) on this \(DeviceWord.noun)."
    }

    static func share(_ ability: IosAbility, with name: String) -> String {
        "Share \(ability.label) with \(RequestText.toVisibleLine(name))."
    }

    static func share(itemNamed item: String, with name: String) -> String {
        "Share \(RequestText.toVisibleLine(item)) with \(RequestText.toVisibleLine(name))."
    }

    static func changes(for name: String) -> String {
        "Let \(RequestText.toVisibleLine(name)) ask to make changes."
    }

    static func mode(_ mode: AgentMode, for name: String) -> String {
        "Change \(RequestText.toVisibleLine(name)) to \(mode.label)."
    }

    static func resume(_ name: String) -> String {
        "Turn access back on for \(RequestText.toVisibleLine(name))."
    }

    @MainActor
    static func connect(_ name: String) -> String {
        "Connect \(RequestText.toVisibleLine(name)) to this \(DeviceWord.noun)."
    }

    @MainActor
    static func linkAddress(to account: String) -> String {
        "Link this \(DeviceWord.noun) to \(account)."
    }
}
