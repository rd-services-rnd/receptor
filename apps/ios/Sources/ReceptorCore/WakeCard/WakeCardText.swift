public struct WakeCardText: Equatable, Sendable {
    public let title: String
    public let ability: IosAbility?
    public let hint: String?

    private static let unnamedApp = "An AI app"

    public static func build(_ state: WakeCardState, isStale: Bool, deviceName: String) -> WakeCardText {
        switch isStale ? .missed : state.phase {
        case .connecting:
            WakeCardText(title: "\(unnamedApp) is waiting", ability: nil, hint: "Open Receptor to connect")
        case .using:
            WakeCardText(
                title: "\(state.agentName ?? unnamedApp) is using this \(deviceName)", ability: state.ability, hint: nil
            )
        case .missed:
            WakeCardText(
                title: "\(unnamedApp) tried to reach this \(deviceName)", ability: nil, hint: "Open Receptor, then ask again"
            )
        }
    }
}
