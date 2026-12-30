public struct WakeCardText: Equatable, Sendable {
    public let title: String
    public let ability: IosAbility?
    public let hint: String?

    static let waiting = WakeCardText(title: "An AI app is waiting", ability: nil, hint: "Open Receptor to connect")

    public static func build(_ state: WakeCardState, isStale: Bool, deviceName: String) -> WakeCardText {
        guard state.phase == .using, !isStale else {
            return .waiting
        }
        return WakeCardText(
            title: "\(state.agentName ?? "An AI app") is using this \(deviceName)", ability: state.ability, hint: nil
        )
    }
}
