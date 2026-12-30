import ReceptorCore

struct RequestNotice: Equatable, OwnerNotice {
    static let failure = AppLogEvent.requestNoticeNotPosted
    static let threadId = "requests"
    static let presentGraceMs: Int64 = 1500

    let id: String
    let title: String
    let body: String

    var threadId: String {
        Self.threadId
    }

    static func build(_ request: CommandAsk, deviceNoun: String) -> RequestNotice {
        RequestNotice(
            id: request.id,
            title: request.agentName,
            body: buildBody(request, deviceNoun: deviceNoun)
        )
    }

    private static func buildBody(_ request: CommandAsk, deviceNoun: String) -> String {
        guard request.steps.isEmpty else {
            return NoticeText.buildRequest(attempt: request.attempt, leavesDevice: request.leavesDevice, deviceNoun: deviceNoun)
        }
        return NoticeText.buildRequest(request.command, change: request.change, deviceNoun: deviceNoun)
    }

    static func shouldPost(isActive: Bool, shownAskId: String?, requestId: String) -> Bool {
        !isActive || shownAskId != requestId
    }
}
