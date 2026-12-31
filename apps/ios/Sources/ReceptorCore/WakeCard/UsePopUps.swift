public struct UsePopUps: VersionedFileContent {
    struct Conversation: Codable, Equatable, Sendable {
        let lastUsedAtMs: Int64
        let hasPoppedUp: Bool
    }

    private struct FirstVersion: Decodable {
        let conversations: [String: Conversation]
    }

    public static let currentVersion = 2
    public static let empty = UsePopUps(conversations: [:])
    static let quietMs: Int64 = 600_000

    let conversations: [String: Conversation]

    public static func upgrade(_ file: EarlierVersionedFile) throws -> UsePopUps? {
        guard file.version == 1 else { return nil }
        return UsePopUps(conversations: try file.parseContent(as: FirstVersion.self).conversations)
    }

    public func adding(_ use: AgentUse, canShow: Bool, atMs nowMs: Int64) -> (next: UsePopUps, shouldPopUp: Bool) {
        var current = conversations.filter { (0..<Self.quietMs).contains(nowMs - $0.value.lastUsedAtMs) }
        let hasPoppedUp = current[use.connectionId]?.hasPoppedUp == true
        let shouldPopUp = canShow && use.canPopUp && !hasPoppedUp
        current[use.connectionId] = Conversation(lastUsedAtMs: nowMs, hasPoppedUp: hasPoppedUp || shouldPopUp)
        return (UsePopUps(conversations: current), shouldPopUp)
    }
}
