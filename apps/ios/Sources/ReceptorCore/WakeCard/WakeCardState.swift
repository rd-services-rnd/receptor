public struct WakeCardState: Codable, Equatable, Hashable, Sendable {
    public enum Phase: String, CaseIterable, Codable, Sendable {
        case connecting = "connecting"
        case using = "using"
        case missed = "missed"
    }

    static let maxAgentNameLength = 40

    public let phase: Phase
    public let agentName: String?
    public let ability: IosAbility?

    public static let connecting = WakeCardState(phase: .connecting, agentName: nil, ability: nil)
    public static let missed = WakeCardState(phase: .missed, agentName: nil, ability: nil)

    public static func using(agentName: String?, ability: IosAbility?) -> WakeCardState {
        WakeCardState(phase: .using, agentName: agentName.flatMap(shorten), ability: ability)
    }

    private static func shorten(_ name: String) -> String? {
        let oneLine = name.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        guard oneLine.count > maxAgentNameLength else {
            return oneLine.isEmpty ? nil : oneLine
        }
        return oneLine.prefix(maxAgentNameLength - 1) + "…"
    }
}
