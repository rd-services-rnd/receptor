public struct ActivityLinkText: Sendable, Equatable {
    public struct Row: Sendable, Equatable {
        public let label: String
        public let value: String
    }

    public let rows: [Row]
    public let endNote: String?

    public static func build(_ link: ActivityLink, state: ActivityLinkState, nowMs: Int64, time: ItemTimeText) -> ActivityLinkText {
        switch state {
        case .working:
            ActivityLinkText(rows: listRows(link, nowMs: nowMs, time: time), endNote: nil)
        case .expired:
            ActivityLinkText(rows: [], endNote: "Expired \(time.buildPast(link.expiresAtMs, nowMs: nowMs))")
        case .ended(let end):
            ActivityLinkText(rows: [], endNote: buildEndNote(end, nowMs: nowMs, time: time))
        }
    }

    private static func listRows(_ link: ActivityLink, nowMs: Int64, time: ItemTimeText) -> [Row] {
        let device = link.device.map { [Row(label: "Only for", value: RequestText.toVisibleLine($0))] } ?? []
        let count = link.isOnce ? "Once, not used yet" : "Any number"
        return [
            Row(label: "Works until", value: time.buildShown(link.expiresAtMs, nowMs: nowMs)),
            Row(label: link.direction == .download ? "Downloads" : "Uploads", value: count),
        ] + device
    }

    private static func buildEndNote(_ end: FileLinkEnd?, nowMs: Int64, time: ItemTimeText) -> String {
        guard let end else {
            return "Ended"
        }
        let when = time.buildPast(end.atMs, nowMs: nowMs)
        return switch end.cause {
        case .used: "Used \(when)"
        case .owner: "Ended by you \(when)"
        case .agent, .access: "Ended \(when)"
        }
    }
}
