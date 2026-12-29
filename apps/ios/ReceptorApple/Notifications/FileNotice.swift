import ReceptorCore

struct FileNotice: Equatable, OwnerNotice {
    enum Subject: Equatable, Sendable {
        case request
        case send
    }

    static let failure = AppLogEvent.fileNoticeNotPosted
    static let requestThreadId = "file-requests"
    static let sendThreadId = "file-sends"
    private static let sendIdPrefix = "send."

    let id: String
    let subject: Subject
    let title: String
    let body: String

    var threadId: String {
        switch subject {
        case .request: Self.requestThreadId
        case .send: Self.sendThreadId
        }
    }

    static func build(_ request: FileRequest, agentName: String) -> FileNotice {
        FileNotice(
            id: request.id,
            subject: .request,
            title: RequestText.toVisibleLine(agentName),
            body: NoticeText.buildFileRequest(request.words)
        )
    }

    static func build(sending link: FileLink) -> FileNotice {
        FileNotice(
            id: sendIdPrefix + link.id,
            subject: .send,
            title: "Open Receptor to send \(RequestText.toVisibleLine(link.name))",
            body: "Keep it open until it’s sent."
        )
    }
}
