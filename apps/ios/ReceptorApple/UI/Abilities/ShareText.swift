import ReceptorCore

enum ShareText {
    static let chooseAgents = "Choose which agents can use it."
    static let noAgents = "You can choose who gets access when you connect an agent."

    static func buildTitle(_ ability: IosAbility) -> String {
        "Share \(ability.label)?"
    }

    @MainActor
    static var offOnDevice: String {
        "Off on this \(DeviceWord.noun)"
    }
}
