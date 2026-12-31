public struct UsePopUps: VersionedFileContent {
    struct Conversation: Codable, Equatable, Sendable {
        let lastUsedAtMs: Int64
        let hasPoppedUp: Bool
    }

    public static let currentVersion = 1
    public static let empty = UsePopUps(isOn: true, conversations: [:])
    static let quietMs: Int64 = 600_000

    public let isOn: Bool
    let conversations: [String: Conversation]

    public func with(isOn: Bool) -> UsePopUps {
        UsePopUps(isOn: isOn, conversations: conversations)
    }

    public func adding(_ use: AgentUse, canShow: Bool, atMs nowMs: Int64) -> (next: UsePopUps, shouldPopUp: Bool) {
        var current = conversations.filter { (0..<Self.quietMs).contains(nowMs - $0.value.lastUsedAtMs) }
        let hasPoppedUp = current[use.connectionId]?.hasPoppedUp == true
        let shouldPopUp = isOn && canShow && use.canPopUp && !hasPoppedUp
        current[use.connectionId] = Conversation(lastUsedAtMs: nowMs, hasPoppedUp: hasPoppedUp || shouldPopUp)
        return (UsePopUps(isOn: isOn, conversations: current), shouldPopUp)
    }
}
