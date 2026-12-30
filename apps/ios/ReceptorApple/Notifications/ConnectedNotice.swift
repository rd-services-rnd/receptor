import ReceptorCore

struct ConnectedNotice: Equatable, OwnerNotice {
    static let failure = AppLogEvent.connectedNoticeNotPosted
    static let threadId = "connected"

    let id: String
    let title: String
    let body: String

    var threadId: String {
        Self.threadId
    }

    static func build(agentId: String, agentName: String) -> ConnectedNotice {
        ConnectedNotice(id: agentId, title: NoticeText.buildConnectedTitle(agentName: agentName), body: NoticeText.connectedLine)
    }
}
